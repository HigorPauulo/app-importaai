package br.com.importaai.admin;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import br.com.importaai.compartilhado.ApiError;
import br.com.importaai.compartilhado.IntegrationRuns;
import br.com.importaai.referencia.ReferenceDao;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AdminService {
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private final AdminDao dao;
    private final ReferenceDao reference;
    private final IntegrationRuns runs;

    AdminService(AdminDao dao, ReferenceDao reference, IntegrationRuns runs) {
        this.dao = dao;
        this.reference = reference;
        this.runs = runs;
    }

    List<Map<String, Object>> users(String query, String status) {
        if (!List.of("", "ACTIVE", "BLOCKED").contains(status)) {
            throw ApiError.invalid("status", "Filtro inválido.");
        }
        return dao.users(query.strip(), status);
    }

    @Transactional
    public void block(long user, long admin) {
        if (!dao.block(user, admin)) {
            throw ApiError.notFound();
        }
        dao.revokeSessionsAndDevices(user);
    }

    public void unblock(long user) {
        if (!dao.unblock(user)) {
            throw ApiError.notFound();
        }
    }

    Map<String, Object> health() {
        return Map.of("runs", runs.recent(), "staleTrackingCount", dao.staleTracking());
    }

    List<ReferenceDao.Rate> rates() {
        return reference.rates(null);
    }

    List<ReferenceDao.Tax> taxes() {
        return reference.taxParameters(null);
    }

    void saveRate(long admin, AdminController.Rate body) {
        if (!reference.currencyExists(body.currency())) {
            throw ApiError.invalid("currency", "Escolha uma moeda ativa.");
        }
        if (body.rateDate().isAfter(LocalDate.now(ZONE))) {
            throw ApiError.invalid("rateDate", "A cotação não pode ser futura.");
        }
        reference.saveManualRate(admin, body.currency(), body.rateDate(), body.rate());
    }

    void saveTax(long admin, AdminController.Tax body) {
        if (body.validFrom().isBefore(LocalDate.now(ZONE))) {
            throw new ApiError(422, "TAX_PARAMETERS_RETROACTIVE", "Uma versão fiscal não pode começar no passado.");
        }
        if (!reference.publishTax(admin, body.validFrom(), body.thresholdUsd(), body.rateUpToThreshold(),
                body.rateAboveThreshold(), body.deductionUsd(), body.icmsRate())) {
            throw new ApiError(409, "TAX_PARAMETERS_DATE_TAKEN", "Já existe uma versão fiscal para essa data.");
        }
    }
}
