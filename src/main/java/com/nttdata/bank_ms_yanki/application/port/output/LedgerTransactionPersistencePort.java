package com.nttdata.bank_ms_yanki.application.port.output;

import com.nttdata.bank_ms_yanki.domain.ledger.LedgerTransaction;
import io.reactivex.rxjava3.core.Completable;

public interface LedgerTransactionPersistencePort {
	Completable post(LedgerTransaction transaction);
}
