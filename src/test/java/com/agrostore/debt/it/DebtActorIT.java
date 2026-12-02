package com.agrostore.debt.it;

import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.service.CurrentActor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HIGH-S4 (security review): the ledger is an audit trail, and it recorded no "who". The access
 * token was validated and then discarded, so after money was forgiven the owner could see that
 * 40 000 000 ₫ of principal went with reason "x" and could not tell whether it was a clerk, the
 * owner or a stranger — no non-repudiation, and no way to scope a cleanup to one account.
 *
 * <p>{@code V14__debt_actor.sql} adds {@code created_by} to the ledger, the receipts and the
 * waivers (plus {@code revoked_by}); it is written once, {@code updatable = false}, like every
 * other ledger column, so D4 is untouched.
 */
@AutoConfigureMockMvc
class DebtActorIT extends DebtIntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired CurrentActor currentActor;

    private List<DebtLedgerEntry> ledger(Long customerId) {
        return ledgerRepository.findByCustomerIdOrderByIdAsc(customerId);
    }

    @Test
    @DisplayName("every money event of a request records the authenticated principal")
    void httpWritesRecordTheirActor() throws Exception {
        Long customerId = customer(0, "2.00", "5000000.00");

        mvc.perform(post("/api/v1/customers/" + customerId + "/debt/opening-balance")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", key())
                        .content("{\"amount\":1000000.00,\"openedOn\":\""
                                + LocalDate.now().minusDays(10) + "\"}")
                        .with(user("ba.bay").roles("MANAGER")))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/debt-payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", key())
                        .content("{\"customerId\":" + customerId + ",\"amount\":400000.00}")
                        .with(user("chi.hoa").roles("USER")))
                .andExpect(status().isCreated());

        List<DebtLedgerEntry> entries = ledger(customerId);
        assertThat(entries).hasSize(2);
        assertThat(entries.get(0).getEntryType()).isEqualTo(DebtEntryType.OPENING_BALANCE);
        assertThat(entries.get(0).getCreatedBy()).isEqualTo("ba.bay");
        assertThat(entries.get(1).getEntryType()).isEqualTo(DebtEntryType.PAYMENT);
        assertThat(entries.get(1).getCreatedBy()).isEqualTo("chi.hoa");

        // The receipt itself carries it too, so "everything this user took" is answerable
        // without walking the ledger.
        assertThat(paymentRepository.findFirstByCustomerIdOrderByPaidOnDescIdDesc(customerId)
                .orElseThrow().getCreatedBy()).isEqualTo("chi.hoa");
    }

    @Test
    @DisplayName("a reversal records who reversed it, not who took the original receipt")
    void aReversalRecordsItsOwnActor() throws Exception {
        Long customerId = customer(0, "2.00", "5000000.00");
        openingBalance(customerId, "1000000.00", LocalDate.now().minusDays(10),
                LocalDate.now().minusDays(5));

        mvc.perform(post("/api/v1/debt-payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", key())
                        .content("{\"customerId\":" + customerId + ",\"amount\":100000.00}")
                        .with(user("chi.hoa").roles("USER")))
                .andExpect(status().isCreated());
        Long paymentId = paymentRepository
                .findFirstByCustomerIdOrderByPaidOnDescIdDesc(customerId).orElseThrow().getId();

        mvc.perform(post("/api/v1/debt-payments/" + paymentId + "/reverse")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", key())
                        .content("{\"reason\":\"thu nhầm\"}")
                        .with(user("ba.bay").roles("MANAGER")))
                .andExpect(status().isCreated());

        DebtLedgerEntry reversal = ledger(customerId).getLast();
        assertThat(reversal.getEntryType()).isEqualTo(DebtEntryType.PAYMENT_REVERSAL);
        assertThat(reversal.getCreatedBy()).isEqualTo("ba.bay");
    }

    @Test
    @DisplayName("a writer with no principal at all is 'system', never blank")
    void aContextFreeWriterIsSystem() {
        Long customerId = customer(0, "2.00");
        // The test helper writes straight through the ledger service with no SecurityContext,
        // which is the shape of any future batch or ops task.
        openingBalance(customerId, "500000.00", LocalDate.now().minusDays(3),
                LocalDate.now().plusDays(27));

        assertThat(ledger(customerId).getFirst().getCreatedBy()).isEqualTo(CurrentActor.SYSTEM);
    }

    @Test
    @DisplayName("callAs restores the previous actor, so a nested job stays attributable")
    void callAsNests() {
        String outer = currentActor.callAs("system:outer", () ->
                currentActor.callAs("system:inner", currentActor::name) + "|" + currentActor.name());
        assertThat(outer).isEqualTo("system:inner|system:outer");
        assertThat(currentActor.name()).isEqualTo(CurrentActor.SYSTEM);
    }
}
