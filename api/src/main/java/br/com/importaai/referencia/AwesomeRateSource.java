package br.com.importaai.referencia;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class AwesomeRateSource implements ExchangeRateSource {
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final String BASE = "https://economia.awesomeapi.com.br/json";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json;

    AwesomeRateSource(JsonMapper json) {
        this.json = json;
    }

    @Override
    public Optional<Quote> latest(String currency, LocalDate first, LocalDate last) throws IOException, InterruptedException {
        // https://docs.awesomeapi.com.br/api-de-moedas
        if (!"CNY".equals(currency)) {
            return Optional.empty();
        }
        boolean current = last.equals(LocalDate.now(ZONE));
        String url = current ? BASE + "/last/CNY-BRL" : BASE + "/daily/CNY-BRL/8?start_date="
                + DateTimeFormatter.BASIC_ISO_DATE.format(first) + "&end_date=" + DateTimeFormatter.BASIC_ISO_DATE.format(last);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
                .header("Accept", "application/json").GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("O serviço de câmbio retornou HTTP " + response.statusCode());
        }
        JsonNode body = json.readTree(response.body());
        JsonNode quote = current ? body.path("CNYBRL") : body.path(0);
        if (quote.isMissingNode() || !quote.hasNonNull("ask") || !quote.hasNonNull("timestamp")) {
            return Optional.empty();
        }
        LocalDate date = Instant.ofEpochSecond(Long.parseLong(quote.path("timestamp").asString()))
                .atZone(ZONE).toLocalDate();
        if (date.isAfter(last) || date.isBefore(first)) {
            return Optional.empty();
        }
        return Optional.of(new Quote(date, new BigDecimal(quote.path("ask").asString())));
    }
}
