package br.com.importaai.referencia;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class PtaxSource implements ExchangeRateSource {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM-dd-yyyy");
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json;

    PtaxSource(JsonMapper json) {
        this.json = json;
    }

    @Override
    public Optional<Quote> latest(String currency, LocalDate first, LocalDate last) throws IOException, InterruptedException {
        // https://olinda.bcb.gov.br/olinda/servico/PTAX/versao/v1/documentacao
        String url = "https://olinda.bcb.gov.br/olinda/servico/PTAX/versao/v1/odata/"
                + "CotacaoMoedaPeriodo(moeda=@moeda,dataInicial=@dataInicial,dataFinalCotacao=@dataFinalCotacao)"
                + "?@moeda=%27" + currency + "%27&@dataInicial=%27" + DATE.format(first)
                + "%27&@dataFinalCotacao=%27" + DATE.format(last)
                + "%27&$filter=tipoBoletim%20eq%20%27Fechamento%27&$orderby=dataHoraCotacao%20desc&$top=1&$format=json";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
                .header("Accept", "application/json").GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("A PTAX retornou HTTP " + response.statusCode());
        }
        JsonNode quotes = json.readTree(response.body()).path("value");
        if (quotes.isEmpty()) {
            return Optional.empty();
        }
        JsonNode quote = quotes.get(0);
        return Optional.of(new Quote(LocalDate.parse(quote.path("dataHoraCotacao").asString().substring(0, 10)),
                quote.path("cotacaoVenda").decimalValue()));
    }
}
