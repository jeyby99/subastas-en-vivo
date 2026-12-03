package com.liveauctions.api.auction.application.port.out;

import java.util.function.Supplier;

/** Runs work all-or-nothing: if it throws, nothing it wrote is kept. */
public interface Transactions {

    <T> T inTransaction(Supplier<T> work);
}