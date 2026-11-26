package com.nttdata.bank_ms_yanki.application.service;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.nttdata.bank_ms_yanki.application.port.output.LedgerTransactionPersistencePort;
import com.nttdata.bank_ms_yanki.domain.ledger.EntrySide;
import com.nttdata.bank_ms_yanki.domain.ledger.LedgerEntry;
import com.nttdata.bank_ms_yanki.domain.ledger.LedgerTransaction;
import com.nttdata.bank_ms_yanki.domain.ledger.LedgerTransactionType;
import io.reactivex.rxjava3.core.Completable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PostLedgerTransactionServiceTest {

	@Mock
	private LedgerTransactionPersistencePort persistencePort;

	@InjectMocks
	private PostLedgerTransactionService service;

	@Test
	void delegatesLedgerPostingToPersistencePort() {
		LedgerTransaction transaction = createBalancedTransaction();
		when(persistencePort.post(transaction)).thenReturn(Completable.complete());

		service.post(transaction).test().assertComplete();

		verify(persistencePort).post(transaction);
	}

	private LedgerTransaction createBalancedTransaction() {
		return new LedgerTransaction(
				UUID.randomUUID(),
				"transaction-1",
				LedgerTransactionType.WALLET_TRANSFER,
				"wallet-payment",
				UUID.randomUUID().toString().replace("-", "").repeat(2),
				"a".repeat(64),
				"correlation-1",
				List.of(
						new LedgerEntry(
								UUID.randomUUID(),
								EntrySide.DEBIT,
								new BigDecimal("25.00"),
								"PEN"),
						new LedgerEntry(
								UUID.randomUUID(),
								EntrySide.CREDIT,
								new BigDecimal("25.00"),
								"PEN")),
				Instant.now());
	}
}
