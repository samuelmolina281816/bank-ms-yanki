package com.nttdata.bank_ms_yanki.application.port.input;

import com.nttdata.bank_ms_yanki.domain.ledger.LedgerTransaction;
import io.reactivex.rxjava3.core.Completable;

public interface PostLedgerTransactionUseCase {
	Completable post(LedgerTransaction transaction);
}
