package com.nttdata.bank_ms_yanki.domain.ledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;

public record LedgerEntry(
		UUID accountId,
		EntrySide side,
		BigDecimal amount,
		String currency) {

	public LedgerEntry {
		Objects.requireNonNull(accountId, "accountId must not be null");
		Objects.requireNonNull(side, "side must not be null");
		Objects.requireNonNull(amount, "amount must not be null");
		Objects.requireNonNull(currency, "currency must not be null");

		if (amount.signum() <= 0) {
			throw new IllegalArgumentException("Ledger entry amount must be positive");
		}
		amount = amount.setScale(2, RoundingMode.UNNECESSARY);
		if (amount.precision() > 19) {
			throw new IllegalArgumentException("Ledger entry amount exceeds supported precision");
		}
		if (!"PEN".equals(currency)) {
			throw new IllegalArgumentException("Only PEN ledger entries are supported");
		}
	}
}
