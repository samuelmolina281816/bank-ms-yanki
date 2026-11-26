package com.nttdata.bank_ms_yanki;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.nttdata.bank_ms_yanki.application.port.output.LedgerTransactionPersistencePort;
import com.nttdata.bank_ms_yanki.domain.ledger.EntrySide;
import com.nttdata.bank_ms_yanki.domain.ledger.LedgerEntry;
import com.nttdata.bank_ms_yanki.domain.ledger.LedgerTransaction;
import com.nttdata.bank_ms_yanki.domain.ledger.LedgerTransactionType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(properties = {
		"spring.sql.init.mode=always",
		"spring.cloud.config.enabled=false",
		"spring.cloud.vault.enabled=false",
		"eureka.client.enabled=false"
})
class BankMsYankiApplicationTests {

	@Container
	private static final PostgreSQLContainer<?> POSTGRES =
			new PostgreSQLContainer<>("postgres:16-alpine");

	@Autowired
	private DatabaseClient databaseClient;

	@Autowired
	private LedgerTransactionPersistencePort ledgerTransactionPersistencePort;

	@DynamicPropertySource
	static void configurePostgres(DynamicPropertyRegistry registry) {
		registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://"
				+ POSTGRES.getHost() + ":" + POSTGRES.getFirstMappedPort()
				+ "/" + POSTGRES.getDatabaseName());
		registry.add("spring.r2dbc.username", POSTGRES::getUsername);
		registry.add("spring.r2dbc.password", POSTGRES::getPassword);
	}

	@Test
	void contextLoads() {
	}

	@Test
	void schemaCreatesWalletLedgerTables() {
		Long tableCount = databaseClient.sql("""
				SELECT COUNT(*) AS table_count
				FROM information_schema.tables
				WHERE table_schema = 'public'
				  AND table_name IN (
				    'wallet_ledger_accounts',
				    'wallet_ledger_transactions',
				    'wallet_ledger_entries',
				    'wallet_balance_projection_internal',
				    'wallet_fund_holds'
				  )
				""")
				.map((row, metadata) -> row.get("table_count", Long.class))
				.one()
				.block();

		assertEquals(5L, tableCount);
	}

	@Test
	void documentAndPhoneAreUniqueForOpenWallets() {
		UUID firstWalletId = createWallet("unique-first-" + UUID.randomUUID());
		UUID secondWalletId = createWallet("unique-second-" + UUID.randomUUID());
		String documentLookup = "a".repeat(64);
		String phoneLookup = "b".repeat(64);

		insertWalletIdentity(firstWalletId, documentLookup);
		insertWalletContact(firstWalletId, phoneLookup);

		assertThrows(DataIntegrityViolationException.class, () ->
				insertWalletIdentity(secondWalletId, documentLookup));
		assertThrows(DataIntegrityViolationException.class, () ->
				insertWalletContact(secondWalletId, phoneLookup));
	}

	@Test
	void closingWalletReleasesDocumentAndPhoneForReuse() {
		UUID firstWalletId = createWallet("reuse-first-" + UUID.randomUUID());
		UUID secondWalletId = createWallet("reuse-second-" + UUID.randomUUID());
		String documentLookup = "c".repeat(64);
		String phoneLookup = "d".repeat(64);
		insertWalletIdentity(firstWalletId, documentLookup);
		insertWalletContact(firstWalletId, phoneLookup);

		databaseClient.sql("""
				UPDATE wallets
				SET status = 'CLOSED', updated_at = CURRENT_TIMESTAMP
				WHERE id = :walletId
				""")
				.bind("walletId", firstWalletId)
				.fetch()
				.rowsUpdated()
				.block();

		insertWalletIdentity(secondWalletId, documentLookup);
		insertWalletContact(secondWalletId, phoneLookup);
	}

	@Test
	void activeImeiIsUniqueAndCanBeReusedAfterWalletClose() {
		UUID firstWalletId = createWallet("imei-first-" + UUID.randomUUID());
		UUID secondWalletId = createWallet("imei-second-" + UUID.randomUUID());
		String imeiLookup = "e".repeat(64);
		insertWalletDevice(firstWalletId, imeiLookup);

		assertThrows(DataIntegrityViolationException.class, () ->
				insertWalletDevice(secondWalletId, imeiLookup));

		databaseClient.sql("""
				UPDATE wallets
				SET status = 'CLOSED', updated_at = CURRENT_TIMESTAMP
				WHERE id = :walletId
				""")
				.bind("walletId", firstWalletId)
				.fetch()
				.rowsUpdated()
				.block();

		insertWalletDevice(secondWalletId, imeiLookup);
	}

	@Test
	void ledgerRejectsUnbalancedPostedTransaction() {
		LedgerFixture fixture = createDraftLedgerTransaction(false);

		assertThrows(DataIntegrityViolationException.class, () ->
				databaseClient.sql("""
						UPDATE wallet_ledger_transactions
						SET status = 'POSTED', posted_at = CURRENT_TIMESTAMP
						WHERE id = :transactionId
						""")
						.bind("transactionId", fixture.transactionId())
						.fetch()
						.rowsUpdated()
						.block());
	}

	@Test
	void ledgerAcceptsBalancedPostedTransaction() {
		LedgerFixture fixture = createDraftLedgerTransaction(true);

		assertEquals(1L, postTransaction(fixture.transactionId()));
	}

	@Test
	void ledgerEntriesCannotChangeAfterPosting() {
		LedgerFixture fixture = createDraftLedgerTransaction(true);
		postTransaction(fixture.transactionId());

		assertThrows(DataIntegrityViolationException.class, () ->
				databaseClient.sql("""
						UPDATE wallet_ledger_entries
						SET amount = 11.00
						WHERE transaction_id = :transactionId
						""")
						.bind("transactionId", fixture.transactionId())
						.fetch()
						.rowsUpdated()
						.block());
	}

	@Test
	void r2dbcAdapterPostsBalancedTransactionAtomically() {
		LedgerAccounts accounts = createLedgerAccounts();
		UUID transactionId = UUID.randomUUID();
		LedgerTransaction transaction = new LedgerTransaction(
				transactionId,
				"txn-" + transactionId,
				LedgerTransactionType.WALLET_TRANSFER,
				"test",
				UUID.randomUUID().toString().replace("-", "").repeat(2),
				"c".repeat(64),
				"test-" + transactionId,
				List.of(
						new LedgerEntry(
								accounts.walletAccountId(),
								EntrySide.DEBIT,
								new BigDecimal("10.00"),
								"PEN"),
						new LedgerEntry(
								accounts.settlementAccountId(),
								EntrySide.CREDIT,
								new BigDecimal("10.00"),
								"PEN")),
				Instant.now());

		ledgerTransactionPersistencePort.post(transaction).blockingAwait();

		String status = databaseClient.sql("""
				SELECT status
				FROM wallet_ledger_transactions
				WHERE id = :transactionId
				""")
				.bind("transactionId", transactionId)
				.map((row, metadata) -> row.get("status", String.class))
				.one()
				.block();
		assertEquals("POSTED", status);
	}

	@Test
	void r2dbcAdapterRollsBackWhenAnEntryCannotBeStored() {
		UUID transactionId = UUID.randomUUID();
		UUID missingAccountId = UUID.randomUUID();
		LedgerTransaction transaction = new LedgerTransaction(
				transactionId,
				"txn-" + transactionId,
				LedgerTransactionType.WALLET_TRANSFER,
				"test",
				UUID.randomUUID().toString().replace("-", "").repeat(2),
				"d".repeat(64),
				"test-" + transactionId,
				List.of(
						new LedgerEntry(
								missingAccountId,
								EntrySide.DEBIT,
								new BigDecimal("10.00"),
								"PEN"),
						new LedgerEntry(
								UUID.randomUUID(),
								EntrySide.CREDIT,
								new BigDecimal("10.00"),
								"PEN")),
				Instant.now());

		assertThrows(DataIntegrityViolationException.class, () ->
				ledgerTransactionPersistencePort.post(transaction).blockingAwait());

		Long transactionCount = databaseClient.sql("""
				SELECT COUNT(*) AS transaction_count
				FROM wallet_ledger_transactions
				WHERE id = :transactionId
				""")
				.bind("transactionId", transactionId)
				.map((row, metadata) -> row.get("transaction_count", Long.class))
				.one()
				.block();
		assertEquals(0L, transactionCount);
	}

	private Long postTransaction(UUID transactionId) {
		return databaseClient.sql("""
				UPDATE wallet_ledger_transactions
				SET status = 'POSTED', posted_at = CURRENT_TIMESTAMP
				WHERE id = :transactionId
				""")
				.bind("transactionId", transactionId)
				.fetch()
				.rowsUpdated()
				.block();
	}

	private UUID createWallet(String walletNumber) {
		UUID walletId = UUID.randomUUID();
		databaseClient.sql("""
				INSERT INTO wallets (id, wallet_number, status, created_at, updated_at)
				VALUES (:id, :walletNumber, 'PENDING', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
				""")
				.bind("id", walletId)
				.bind("walletNumber", walletNumber)
				.fetch()
				.rowsUpdated()
				.block();
		return walletId;
	}

	private void insertWalletIdentity(UUID walletId, String documentLookup) {
		databaseClient.sql("""
				INSERT INTO wallet_identities (
				    wallet_id, document_type, document_ciphertext,
				    document_lookup_hmac, key_version
				)
				VALUES (:walletId, 'DNI', 'encrypted-document', :lookup, 'test')
				""")
				.bind("walletId", walletId)
				.bind("lookup", documentLookup)
				.fetch()
				.rowsUpdated()
				.block();
	}

	private void insertWalletContact(UUID walletId, String phoneLookup) {
		databaseClient.sql("""
				INSERT INTO wallet_contact_points (
				    id, wallet_id, contact_type, value_ciphertext, lookup_hmac,
				    key_version, is_primary, valid_from
				)
				VALUES (
				    :id, :walletId, 'PHONE', 'encrypted-phone', :lookup,
				    'test', TRUE, CURRENT_TIMESTAMP
				)
				""")
				.bind("id", UUID.randomUUID())
				.bind("walletId", walletId)
				.bind("lookup", phoneLookup)
				.fetch()
				.rowsUpdated()
				.block();
	}

	private void insertWalletDevice(UUID walletId, String imeiLookup) {
		databaseClient.sql("""
				INSERT INTO wallet_devices (
				    id, wallet_id, imei_ciphertext, imei_lookup_hmac,
				    key_version, status, registered_at
				)
				VALUES (
				    :id, :walletId, 'encrypted-imei', :lookup,
				    'test', 'ACTIVE', CURRENT_TIMESTAMP
				)
				""")
				.bind("id", UUID.randomUUID())
				.bind("walletId", walletId)
				.bind("lookup", imeiLookup)
				.fetch()
				.rowsUpdated()
				.block();
	}

	private LedgerFixture createDraftLedgerTransaction(boolean balanced) {
		LedgerAccounts accounts = createLedgerAccounts();
		UUID transactionId = UUID.randomUUID();
		String idempotencyKey = UUID.randomUUID().toString().replace("-", "").repeat(2);

		databaseClient.sql("""
				INSERT INTO wallet_ledger_transactions (
				    id, transaction_reference, transaction_type, status, currency,
				    idempotency_scope, idempotency_key_hmac, request_hash,
				    correlation_id, created_at
				)
				VALUES (
				    :id, :reference, 'WALLET_TRANSFER', 'DRAFT', 'PEN',
				    'test', :idempotencyKey, :requestHash,
				    :correlationId, CURRENT_TIMESTAMP
				)
				""")
				.bind("id", transactionId)
				.bind("reference", "txn-" + transactionId)
				.bind("idempotencyKey", idempotencyKey)
				.bind("requestHash", "b".repeat(64))
				.bind("correlationId", "test-" + transactionId)
				.fetch()
				.rowsUpdated()
				.block();

		insertLedgerEntry(transactionId, accounts.walletAccountId(), 1, "DEBIT");
		if (balanced) {
			insertLedgerEntry(transactionId, accounts.settlementAccountId(), 2, "CREDIT");
		}

		return new LedgerFixture(transactionId);
	}

	private LedgerAccounts createLedgerAccounts() {
		UUID walletId = UUID.randomUUID();
		UUID walletAccountId = UUID.randomUUID();
		UUID settlementAccountId = UUID.randomUUID();

		databaseClient.sql("""
				INSERT INTO wallets (id, wallet_number, status, created_at, updated_at)
				VALUES (:id, :walletNumber, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
				""")
				.bind("id", walletId)
				.bind("walletNumber", "test-" + walletId)
				.fetch()
				.rowsUpdated()
				.block();

		insertLedgerAccount(walletAccountId, walletId, "WALLET_LIABILITY", "CREDIT");
		insertLedgerAccount(settlementAccountId, null, "BANK_SETTLEMENT_ASSET", "DEBIT");
		return new LedgerAccounts(walletAccountId, settlementAccountId);
	}

	private void insertLedgerAccount(
			UUID accountId, UUID walletId, String accountType, String normalSide) {
		DatabaseClient.GenericExecuteSpec query = databaseClient.sql("""
				INSERT INTO wallet_ledger_accounts (
				    id, wallet_id, account_code, account_type, normal_side,
				    currency, status, created_at
				)
				VALUES (
				    :id, :walletId, :accountCode, :accountType, :normalSide,
				    'PEN', 'ACTIVE', CURRENT_TIMESTAMP
				)
				""")
				.bind("id", accountId)
				.bind("accountCode", accountType + "-" + accountId)
				.bind("accountType", accountType)
				.bind("normalSide", normalSide);

		if (walletId == null) {
			query = query.bindNull("walletId", UUID.class);
		} else {
			query = query.bind("walletId", walletId);
		}

		query.fetch().rowsUpdated().block();
	}

	private void insertLedgerEntry(
			UUID transactionId, UUID accountId, int entryNumber, String side) {
		databaseClient.sql("""
				INSERT INTO wallet_ledger_entries (
				    id, transaction_id, ledger_account_id, entry_number,
				    entry_side, amount, currency, created_at
				)
				VALUES (
				    :id, :transactionId, :accountId, :entryNumber,
				    :side, 10.00, 'PEN', CURRENT_TIMESTAMP
				)
				""")
				.bind("id", UUID.randomUUID())
				.bind("transactionId", transactionId)
				.bind("accountId", accountId)
				.bind("entryNumber", entryNumber)
				.bind("side", side)
				.fetch()
				.rowsUpdated()
				.block();
	}

	private record LedgerFixture(UUID transactionId) {
	}

	private record LedgerAccounts(UUID walletAccountId, UUID settlementAccountId) {
	}

}
