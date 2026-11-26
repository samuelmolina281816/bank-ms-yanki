package com.nttdata.bank_ms_yanki.infrastructure.adapter.output.persistence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

import com.nttdata.bank_ms_yanki.application.port.output.LedgerTransactionPersistencePort;
import com.nttdata.bank_ms_yanki.domain.ledger.LedgerEntry;
import com.nttdata.bank_ms_yanki.domain.ledger.LedgerTransaction;
import io.reactivex.rxjava3.core.Completable;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class LedgerTransactionR2dbcAdapter implements LedgerTransactionPersistencePort {

	private final DatabaseClient databaseClient;
	private final TransactionalOperator transactionalOperator;

	public LedgerTransactionR2dbcAdapter(
			DatabaseClient databaseClient,
			TransactionalOperator transactionalOperator) {
		this.databaseClient = Objects.requireNonNull(databaseClient);
		this.transactionalOperator = Objects.requireNonNull(transactionalOperator);
	}

	@Override
	public Completable post(LedgerTransaction transaction) {
		Objects.requireNonNull(transaction, "transaction must not be null");
		OffsetDateTime postedAt = OffsetDateTime.ofInstant(transaction.postedAt(), ZoneOffset.UTC);

		Mono<Void> writeTransaction = databaseClient.sql("""
				INSERT INTO wallet_ledger_transactions (
				    id, transaction_reference, transaction_type, status, currency,
				    idempotency_scope, idempotency_key_hmac, request_hash,
				    correlation_id, created_at
				)
				VALUES (
				    :id, :reference, :type, 'DRAFT', 'PEN',
				    :idempotencyScope, :idempotencyKeyHmac, :requestHash,
				    :correlationId, :createdAt
				)
				""")
				.bind("id", transaction.id())
				.bind("reference", transaction.reference())
				.bind("type", transaction.type().name())
				.bind("idempotencyScope", transaction.idempotencyScope())
				.bind("idempotencyKeyHmac", transaction.idempotencyKeyHmac())
				.bind("requestHash", transaction.requestHash())
				.bind("correlationId", transaction.correlationId())
				.bind("createdAt", postedAt)
				.fetch()
				.rowsUpdated()
				.flatMap(rows -> rows == 1
						? insertEntries(transaction)
						: Mono.error(new IllegalStateException(
								"Ledger transaction was not persisted")))
				.then(Mono.defer(() -> databaseClient.sql("""
						UPDATE wallet_ledger_transactions
						SET status = 'POSTED', posted_at = :postedAt
						WHERE id = :id AND status = 'DRAFT'
						""")
						.bind("postedAt", postedAt)
						.bind("id", transaction.id())
						.fetch()
						.rowsUpdated()
						.flatMap(rows -> rows == 1
								? Mono.empty()
								: Mono.error(new IllegalStateException(
										"Draft ledger transaction could not be posted")))))
				.then();

		return Completable.fromPublisher(transactionalOperator.transactional(writeTransaction));
	}

	private Mono<Void> insertEntries(LedgerTransaction transaction) {
		return Flux.range(0, transaction.entries().size())
				.concatMap(index -> insertEntry(
						transaction, transaction.entries().get(index), index + 1))
				.then();
	}

	private Mono<Long> insertEntry(
			LedgerTransaction transaction, LedgerEntry entry, int entryNumber) {
		return databaseClient.sql("""
				INSERT INTO wallet_ledger_entries (
				    id, transaction_id, ledger_account_id, entry_number,
				    entry_side, amount, currency, created_at
				)
				VALUES (
				    :id, :transactionId, :accountId, :entryNumber,
				    :side, :amount, :currency, :createdAt
				)
				""")
				.bind("id", UUID.randomUUID())
				.bind("transactionId", transaction.id())
				.bind("accountId", entry.accountId())
				.bind("entryNumber", entryNumber)
				.bind("side", entry.side().name())
				.bind("amount", entry.amount())
				.bind("currency", entry.currency())
				.bind("createdAt", OffsetDateTime.ofInstant(transaction.postedAt(), ZoneOffset.UTC))
				.fetch()
				.rowsUpdated();
	}
}
