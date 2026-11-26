package com.nttdata.bank_ms_yanki.domain.wallet;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record Wallet(
		UUID id,
		String walletNumber,
		WalletStatus status,
		Instant createdAt,
		Instant updatedAt,
		long version) {

	public Wallet {
		Objects.requireNonNull(id, "id must not be null");
		Objects.requireNonNull(walletNumber, "walletNumber must not be null");
		Objects.requireNonNull(status, "status must not be null");
		Objects.requireNonNull(createdAt, "createdAt must not be null");
		Objects.requireNonNull(updatedAt, "updatedAt must not be null");

		if (walletNumber.isBlank() || walletNumber.length() > 64) {
			throw new IllegalArgumentException("walletNumber must contain 1 to 64 characters");
		}
		if (updatedAt.isBefore(createdAt)) {
			throw new IllegalArgumentException("updatedAt must not be before createdAt");
		}
		if (version < 0) {
			throw new IllegalArgumentException("version must not be negative");
		}
	}

	public static Wallet register(UUID id, String walletNumber, Instant registeredAt) {
		return new Wallet(id, walletNumber, WalletStatus.PENDING,
				registeredAt, registeredAt, 0);
	}

	public Wallet transitionTo(WalletStatus nextStatus, Instant changedAt) {
		Objects.requireNonNull(nextStatus, "nextStatus must not be null");
		Objects.requireNonNull(changedAt, "changedAt must not be null");

		boolean allowed = switch (status) {
			case PENDING -> nextStatus == WalletStatus.ACTIVE
					|| nextStatus == WalletStatus.CLOSED;
			case ACTIVE -> nextStatus == WalletStatus.BLOCKED
					|| nextStatus == WalletStatus.CLOSED;
			case BLOCKED -> nextStatus == WalletStatus.ACTIVE
					|| nextStatus == WalletStatus.CLOSED;
			case CLOSED -> false;
		};

		if (!allowed) {
			throw new IllegalStateException(
					"Wallet cannot transition from " + status + " to " + nextStatus);
		}
		if (changedAt.isBefore(updatedAt)) {
			throw new IllegalArgumentException("changedAt must not be before updatedAt");
		}

		return new Wallet(id, walletNumber, nextStatus, createdAt, changedAt, version + 1);
	}
}
