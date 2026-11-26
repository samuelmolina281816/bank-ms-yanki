package com.nttdata.bank_ms_yanki.domain.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class LedgerTransactionTest {

	@Test
	void acceptsBalancedEntries() {
		LedgerTransaction transaction = createTransaction(
				entry(EntrySide.DEBIT, "12.50"),
				entry(EntrySide.CREDIT, "12.50"));

		assertEquals(2, transaction.entries().size());
		assertEquals(new BigDecimal("12.50"), transaction.entries().get(0).amount());
	}

	@Test
	void rejectsUnbalancedEntries() {
		assertThrows(IllegalArgumentException.class, () -> createTransaction(
				entry(EntrySide.DEBIT, "12.50"),
				entry(EntrySide.CREDIT, "12.49")));
	}

	@Test
	void rejectsUnsupportedCurrency() {
		assertThrows(IllegalArgumentException.class, () -> new LedgerEntry(
				UUID.randomUUID(),
				EntrySide.DEBIT,
				new BigDecimal("1.00"),
				"USD"));
	}

	@Test
	void rejectsAmountsWithUnsupportedPrecision() {
		assertThrows(ArithmeticException.class, () -> new LedgerEntry(
				UUID.randomUUID(),
				EntrySide.DEBIT,
				new BigDecimal("1.001"),
				"PEN"));
	}

	@Test
	void rejectsAmountsExceedingDatabasePrecision() {
		assertThrows(IllegalArgumentException.class, () -> new LedgerEntry(
				UUID.randomUUID(),
				EntrySide.DEBIT,
				new BigDecimal("100000000000000000.00"),
				"PEN"));
	}

	private LedgerTransaction createTransaction(LedgerEntry... entries) {
		return new LedgerTransaction(
				UUID.randomUUID(),
				"payment-1",
				LedgerTransactionType.WALLET_TRANSFER,
				"test",
				UUID.randomUUID().toString().replace("-", "").repeat(2),
				"b".repeat(64),
				"correlation-1",
				List.of(entries),
				Instant.now());
	}

	private LedgerEntry entry(EntrySide side, String amount) {
		return new LedgerEntry(
				UUID.randomUUID(),
				side,
				new BigDecimal(amount),
				"PEN");
	}
}
