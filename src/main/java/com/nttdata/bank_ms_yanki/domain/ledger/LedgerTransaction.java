package com.nttdata.bank_ms_yanki.domain.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record LedgerTransaction(
		UUID id,
		String reference,
		LedgerTransactionType type,
		String idempotencyScope,
		String idempotencyKeyHmac,
		String requestHash,
		String correlationId,
		List<LedgerEntry> entries,
		Instant postedAt) {

	public LedgerTransaction {
		Objects.requireNonNull(id, "id must not be null");
		Objects.requireNonNull(reference, "reference must not be null");
		Objects.requireNonNull(type, "type must not be null");
		Objects.requireNonNull(idempotencyScope, "idempotencyScope must not be null");
		Objects.requireNonNull(idempotencyKeyHmac, "idempotencyKeyHmac must not be null");
		Objects.requireNonNull(requestHash, "requestHash must not be null");
		Objects.requireNonNull(correlationId, "correlationId must not be null");
		Objects.requireNonNull(entries, "entries must not be null");
		Objects.requireNonNull(postedAt, "postedAt must not be null");

		if (reference.isBlank() || idempotencyScope.isBlank() || correlationId.isBlank()) {
			throw new IllegalArgumentException("Ledger transaction identifiers must not be blank");
		}
		if (!idempotencyKeyHmac.matches("[0-9a-fA-F]{64}")
				|| !requestHash.matches("[0-9a-fA-F]{64}")) {
			throw new IllegalArgumentException("Ledger idempotency hashes must be 64 hexadecimal characters");
		}
		entries = List.copyOf(entries);
		if (entries.size() < 2) {
			throw new IllegalArgumentException("A posted ledger transaction requires two entries");
		}
		if (entries.stream().map(LedgerEntry::currency).distinct().count() != 1) {
			throw new IllegalArgumentException("Ledger transaction entries must use one currency");
		}

		BigDecimal debits = entries.stream()
				.filter(entry -> entry.side() == EntrySide.DEBIT)
				.map(LedgerEntry::amount)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
		BigDecimal credits = entries.stream()
				.filter(entry -> entry.side() == EntrySide.CREDIT)
				.map(LedgerEntry::amount)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
		if (debits.signum() <= 0 || debits.compareTo(credits) != 0) {
			throw new IllegalArgumentException("Posted ledger transaction must balance");
		}
	}
}
