package br.com.importaai.referencia;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

interface ExchangeRateSource {
    record Quote(LocalDate date, BigDecimal rate) {}

    Optional<Quote> latest(String currency, LocalDate first, LocalDate last) throws IOException, InterruptedException;
}
