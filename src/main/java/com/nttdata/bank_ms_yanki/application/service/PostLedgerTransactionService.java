package com.nttdata.bank_ms_yanki.application.service;

import java.util.Objects;

import com.nttdata.bank_ms_yanki.application.port.input.PostLedgerTransactionUseCase;
import com.nttdata.bank_ms_yanki.application.port.output.LedgerTransactionPersistencePort;
import com.nttdata.bank_ms_yanki.domain.ledger.LedgerTransaction;
import io.reactivex.rxjava3.core.Completable;
import org.springframework.stereotype.Service;

@Service
public class PostLedgerTransactionService implements PostLedgerTransactionUseCase {

	private final LedgerTransactionPersistencePort persistencePort;

	public PostLedgerTransactionService(LedgerTransactionPersistencePort persistencePort) {
		this.persistencePort = Objects.requireNonNull(persistencePort);
	}

	@Override
	public Completable post(LedgerTransaction transaction) {
		return persistencePort.post(Objects.requireNonNull(transaction));
	}
}
