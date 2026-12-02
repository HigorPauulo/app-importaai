package br.com.importaai.rastreio;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "importaai.tracking.simulated", havingValue = "true")
class SimulatedTrackingSource implements TrackingSource {
    @Override
    public boolean recognizes(String code) {
        return List.of("IMPORTAAI01", "IMPORTAAI02", "IMPORTAAI03").contains(code);
    }

    @Override
    public List<Event> events(String code, LocalDate purchaseDate) {
        OffsetDateTime postedAt = purchaseDate.atStartOfDay(PurchaseStates.ZONE).toOffsetDateTime();
        OffsetDateTime checkpoint = postedAt.plusMinutes(1);
        return switch (code) {
            case "IMPORTAAI01" -> List.of(
                    new Event(postedAt, "Postado na origem (simulação)", "China", "POSTED"),
                    new Event(checkpoint, "Objeto recebido pelos Correios do Brasil (simulação)", "Curitiba/PR", "ARRIVED_BRAZIL"),
                    new Event(checkpoint.plusMinutes(1), "Aguardando pagamento de taxa (simulação)", "Curitiba/PR", "AWAITING_PAYMENT"));
            case "IMPORTAAI02" -> List.of(
                    new Event(postedAt, "Em trânsito internacional (simulação)", "China", "INTERNATIONAL_TRANSIT"));
            case "IMPORTAAI03" -> List.of(
                    new Event(postedAt, "Postado na origem (simulação)", "China", "POSTED"),
                    new Event(checkpoint, "Entregue (simulação)", "Goiânia/GO", "DELIVERED"));
            default -> List.of();
        };
    }
}
