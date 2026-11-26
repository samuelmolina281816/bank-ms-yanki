package com.nttdata.bank_ms_yanki.domain.wallet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class WalletTest {

	@Test
	void registersWalletInPendingState() {
		Instant registeredAt = Instant.parse("2026-01-01T10:00:00Z");

		Wallet wallet = Wallet.register(UUID.randomUUID(), "wallet-reference",
				registeredAt);

		assertEquals(WalletStatus.PENDING, wallet.status());
		assertEquals(registeredAt, wallet.createdAt());
		assertEquals(registeredAt, wallet.updatedAt());
		assertEquals(0, wallet.version());
	}

	@Test
	void rejectsBlankWalletNumber() {
		assertThrows(IllegalArgumentException.class, () -> Wallet.register(
				UUID.randomUUID(), " ", Instant.now()));
	}

	@Test
	void rejectsWalletNumberLongerThanPersistenceLimit() {
		assertThrows(IllegalArgumentException.class, () -> Wallet.register(
				UUID.randomUUID(), "w".repeat(65), Instant.now()));
	}

	@Test
	void rejectsUpdatedTimeBeforeCreationTime() {
		Instant createdAt = Instant.parse("2026-01-01T10:00:00Z");

		assertThrows(IllegalArgumentException.class, () -> new Wallet(
				UUID.randomUUID(), "wallet-reference", WalletStatus.PENDING,
				createdAt, createdAt.minusSeconds(1), 0));
	}

	@Test
	void activatesPendingWalletAndAdvancesVersion() {
		Instant registeredAt = Instant.parse("2026-01-01T10:00:00Z");
		Instant activatedAt = registeredAt.plusSeconds(60);
		Wallet wallet = Wallet.register(UUID.randomUUID(), "wallet-reference", registeredAt);

		Wallet activeWallet = wallet.transitionTo(WalletStatus.ACTIVE, activatedAt);

		assertEquals(WalletStatus.ACTIVE, activeWallet.status());
		assertEquals(activatedAt, activeWallet.updatedAt());
		assertEquals(1, activeWallet.version());
	}

	@Test
	void allowsUnblockingWalletAndClosingIt() {
		Instant registeredAt = Instant.parse("2026-01-01T10:00:00Z");
		Wallet wallet = Wallet.register(UUID.randomUUID(), "wallet-reference", registeredAt)
				.transitionTo(WalletStatus.ACTIVE, registeredAt.plusSeconds(1))
				.transitionTo(WalletStatus.BLOCKED, registeredAt.plusSeconds(2))
				.transitionTo(WalletStatus.ACTIVE, registeredAt.plusSeconds(3))
				.transitionTo(WalletStatus.CLOSED, registeredAt.plusSeconds(4));

		assertEquals(WalletStatus.CLOSED, wallet.status());
		assertEquals(4, wallet.version());
	}

	@Test
	void rejectsInvalidWalletStateTransitions() {
		Instant registeredAt = Instant.parse("2026-01-01T10:00:00Z");
		Wallet pendingWallet = Wallet.register(UUID.randomUUID(), "wallet-reference", registeredAt);
		Wallet closedWallet = pendingWallet.transitionTo(
				WalletStatus.CLOSED, registeredAt.plusSeconds(1));

		assertThrows(IllegalStateException.class, () ->
				pendingWallet.transitionTo(WalletStatus.BLOCKED, registeredAt.plusSeconds(1)));
		assertThrows(IllegalStateException.class, () ->
				closedWallet.transitionTo(WalletStatus.ACTIVE, registeredAt.plusSeconds(2)));
	}

	@Test
	void rejectsTransitionTimeBeforeLastUpdate() {
		Instant registeredAt = Instant.parse("2026-01-01T10:00:00Z");
		Wallet wallet = Wallet.register(UUID.randomUUID(), "wallet-reference", registeredAt);
		Instant activationTime = registeredAt.plusSeconds(5);

		assertThrows(IllegalArgumentException.class, () ->
				wallet.transitionTo(WalletStatus.ACTIVE, activationTime)
						.transitionTo(WalletStatus.BLOCKED, activationTime.minusSeconds(1)));
	}
}
