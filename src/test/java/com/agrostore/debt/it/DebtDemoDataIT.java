package com.agrostore.debt.it;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * STEP 9 — {@code DebtDataInitializer}: the app seeds on an empty database without errors and
 * {@code GET /debt/overdue} plus {@code GET /customers/{id}/debt} answer with sensible data.
 * The demo rows go through the real services, so they must also reconcile (D5).
 */
@AutoConfigureMockMvc
@WithMockUser
class DebtDemoDataIT extends DebtIntegrationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private Customer demoCustomer(String phone) {
        return customerRepository.findAll().stream()
                .filter(customer -> phone.equals(customer.getPhone()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("demo customer " + phone + " was not seeded"));
    }

    @Test
    @DisplayName("D7: the demo book has an explicit grace of 0 and one of 30 — no silent default")
    void graceDaysAreExplicit() {
        assertThat(demoCustomer("0901000001").getDebtInterestGraceDays()).isZero();
        assertThat(demoCustomer("0901000002").getDebtInterestGraceDays()).isEqualTo(30);
        assertThat(customerRepository.findAll().stream()
                .filter(customer -> customer.getPhone() != null
                        && customer.getPhone().startsWith("09010000"))
                .map(Customer::getDebtInterestGraceDays))
                .doesNotContainNull();
    }

    @Test
    @DisplayName("A credit sale left unpaid, one partly paid and one settled by a payment")
    void creditSalesCoverEveryState() throws Exception {
        Long unpaidCustomer = demoCustomer("0901000002").getId();
        List<CustomerDebt> unpaidDebts = debtRepository.findByCustomerIdOrderByIdAsc(unpaidCustomer);
        assertThat(unpaidDebts).hasSize(1);
        assertThat(unpaidDebts.get(0).getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(unpaidDebts.get(0).getPrincipalRemaining())
                .isEqualByComparingTo(unpaidDebts.get(0).getPrincipalAmount());

        Long partialCustomer = demoCustomer("0901000003").getId();
        JsonNode sales = json.readTree(mvc.perform(get("/api/v1/sales")
                        .param("customerId", partialCustomer.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        JsonNode sale = sales.get("content").get(0);
        assertThat(sale.get("amountPaid").asDouble()).isEqualTo(200_000.00);
        assertThat(sale.get("debtAmount").asDouble()).isGreaterThan(0);
        // §F invariant: total = prepaidApplied + amountPaid + debtAmount
        assertThat(sale.get("totalAmount").asDouble()).isEqualTo(
                sale.get("prepaidApplied").asDouble() + sale.get("amountPaid").asDouble()
                        + sale.get("debtAmount").asDouble());

        Long settledCustomer = demoCustomer("0901000004").getId();
        assertThat(debtRepository.findByCustomerIdOrderByIdAsc(settledCustomer))
                .allMatch(debt -> debt.getStatus() == DebtStatus.SETTLED);
        mvc.perform(get("/api/v1/customers/{id}/debt", settledCustomer))
                .andExpect(status().isOk());
        assertThat(ledgerService.project(settledCustomer).balance())
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("GET /debt/overdue lists the 75-day-old demo debt with its accrued interest")
    void overdueListIsSensible() throws Exception {
        Long overdueCustomer = demoCustomer("0901000001").getId();
        CustomerDebt debt = debtRepository.findByCustomerIdOrderByIdAsc(overdueCustomer).get(0);
        assertThat(debt.getInterestAccrued()).isGreaterThan(BigDecimal.ZERO);
        assertThat(debt.getLastAccrualDate()).isNotNull();

        JsonNode page = json.readTree(mvc.perform(get("/api/v1/debt/overdue").param("size", "200"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        JsonNode row = StreamSupport.stream(page.get("content").spliterator(), false)
                .filter(node -> node.get("customerId").asLong() == overdueCustomer)
                .findFirst()
                .orElseThrow(() -> new AssertionError("the overdue demo customer is missing"));
        assertThat(row.get("daysOverdue").asLong()).isGreaterThanOrEqualTo(75);
        assertThat(row.get("overdueAmount").asDouble()).isGreaterThan(3_000_000.00);
    }

    @Test
    @DisplayName("GET /customers/{id}/debt: the demo store-credit holder has balance 0, credit 200 000")
    void storeCreditHolderIsSensible() throws Exception {
        Long creditHolder = demoCustomer("0901000005").getId();
        mvc.perform(get("/api/v1/customers/{id}/debt", creditHolder))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.storeCredit").value(200000.00))
                .andExpect(jsonPath("$.openDebtCount").value(0));
    }

    @Test
    @DisplayName("One active waiver covers today, and the demo book reconciles")
    void waiverAndReconcile() {
        Long waived = demoCustomer("0901000001").getId();
        assertThat(waiverRepository.findCovering(waived, LocalDate.now(), LocalDate.now()))
                .anyMatch(waiver -> waiver.getRevokedOn() == null);

        List<Long> demoIds = customerRepository.findAll().stream()
                .filter(customer -> customer.getPhone() != null
                        && customer.getPhone().startsWith("09010000"))
                .map(Customer::getId)
                .toList();
        assertThat(allDivergences().stream()
                .map(comparison -> comparison.customerId())
                .filter(demoIds::contains)
                .toList()).isEmpty();
    }
}
