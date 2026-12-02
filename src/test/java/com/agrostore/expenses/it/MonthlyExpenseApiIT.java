package com.agrostore.expenses.it;

import com.agrostore.inventory.it.InventoryIntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * FIN-10 CRUD surface of {@code /api/v1/expenses/monthly} (contract §B and §C): the upsert
 * round-trip, the two error codes the screen branches on, role gating and the validation shape.
 *
 * <p>Every case owns its own calendar month in 2016 — months no report test asserts on — and
 * deletes the row first, because the MySQL container and the Spring context are shared by the
 * whole suite.
 */
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
class MonthlyExpenseApiIT extends InventoryIntegrationTestBase {

    private static final String PATH = "/api/v1/expenses/monthly";

    @Autowired MockMvc mvc;

    private void clear(String periodMonth) {
        jdbc.update("DELETE FROM monthly_operating_expenses WHERE period_month = ?", periodMonth);
    }

    private static String body(String electricity, String lines) {
        return """
                {"electricityCost": %s, "note": "IT", "lines": %s}
                """.formatted(electricity, lines);
    }

    @Test
    @DisplayName("§C — PUT creates, GET reads it back, PUT replaces, DELETE removes, GET is then 404")
    void crudRoundTrip() throws Exception {
        String month = "2016-02";
        clear(month);

        // Create: upsert returns 200 with the stored resource (A1 — never 201).
        mvc.perform(put(PATH + "/" + month)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("380000", """
                                [{"label": "Tiền thuê mặt bằng", "amount": 4000000},
                                 {"label": "Nước", "amount": 120000}]""")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodMonth").value(month))
                .andExpect(jsonPath("$.electricityCost").value(380000.00))
                .andExpect(jsonPath("$.otherExpenses").value(4120000.00))
                .andExpect(jsonPath("$.totalExpenses").value(4500000.00))
                .andExpect(jsonPath("$.lines.length()").value(2))
                .andExpect(jsonPath("$.lines[0].sortOrder").value(0))
                .andExpect(jsonPath("$.lines[1].sortOrder").value(1));

        mvc.perform(get(PATH + "/" + month))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.electricityCost").value(380000.00))
                .andExpect(jsonPath("$.lines.length()").value(2));

        // The month shows up in the list endpoint for a range that contains it.
        mvc.perform(get(PATH).param("from", "2016-01").param("to", "2016-03"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.periodMonth == '2016-02')].totalExpenses")
                        .value(org.hamcrest.Matchers.hasItem(4500000.00)));

        // Replace: one line instead of two, and the totals follow.
        mvc.perform(put(PATH + "/" + month)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("900000", """
                                [{"label": "Xăng xe", "amount": 150000}]""")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.electricityCost").value(900000.00))
                .andExpect(jsonPath("$.otherExpenses").value(150000.00))
                .andExpect(jsonPath("$.totalExpenses").value(1050000.00))
                .andExpect(jsonPath("$.lines.length()").value(1))
                .andExpect(jsonPath("$.lines[0].label").value("Xăng xe"));

        mvc.perform(delete(PATH + "/" + month)).andExpect(status().isNoContent());

        mvc.perform(get(PATH + "/" + month))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MONTHLY_EXPENSE_NOT_FOUND"));
        mvc.perform(delete(PATH + "/" + month))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MONTHLY_EXPENSE_NOT_FOUND"));
    }

    @Test
    @DisplayName("§C — a month with electricity only is accepted; lines may be absent entirely")
    void electricityOnlyMonthIsAccepted() throws Exception {
        String month = "2016-04";
        clear(month);

        mvc.perform(put(PATH + "/" + month)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"electricityCost\": 500000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.otherExpenses").value(0.00))
                .andExpect(jsonPath("$.totalExpenses").value(500000.00))
                .andExpect(jsonPath("$.lines.length()").value(0));

        clear(month);
    }

    @Test
    @DisplayName("D-X2 — USER is refused on every verb, ADMIN and MANAGER are served")
    void onlyAdminAndManagerMayTouchExpenses() throws Exception {
        String month = "2016-06";
        clear(month);
        String payload = body("100000", "[]");

        mvc.perform(get(PATH).with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(get(PATH + "/" + month).with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(put(PATH + "/" + month).with(user("clerk").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
        mvc.perform(delete(PATH + "/" + month).with(user("clerk").roles("USER")))
                .andExpect(status().isForbidden());

        // The refusal is the role, not the payload: the same request succeeds for ADMIN…
        mvc.perform(put(PATH + "/" + month).with(user("owner").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());
        // …and for MANAGER, who runs the shop day to day.
        mvc.perform(get(PATH + "/" + month).with(user("mgr").roles("MANAGER")))
                .andExpect(status().isOk());
        mvc.perform(delete(PATH + "/" + month).with(user("mgr").roles("MANAGER")))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("§C — negative money is refused 400 and nothing is stored")
    void negativeMoneyIsRejected() throws Exception {
        // NOTE (pre-existing config defect, see handoff): contract §B says bean-validation
        // failures keep the {error: "Validation Failed", errors: {field: message}} body of
        // GlobalExceptionHandler#handleValidation. They do not. application.properties sets
        // spring.mvc.problemdetails.enabled=true, whose ProblemDetailsExceptionHandler is
        // @Order(0) and therefore wins over the unordered @RestControllerAdvice, so every
        // MethodArgumentNotValidException answers an RFC 9457 ProblemDetail
        // ({type, title, status, detail, instance}) with no per-field "errors" map. This test
        // pins the behaviour that actually ships: 400, and nothing stored. It is not FIN-10's
        // regression — it applies to every @Valid body in the application.
        String month = "2016-08";
        clear(month);

        mvc.perform(put(PATH + "/" + month)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("-1", "[]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").exists());

        mvc.perform(put(PATH + "/" + month)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("100000", """
                                [{"label": "Xăng xe", "amount": -5}]""")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").exists());

        // A blank label is refused too — an unlabelled cost is unreadable on the statement.
        mvc.perform(put(PATH + "/" + month)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("100000", """
                                [{"label": "  ", "amount": 1000}]""")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // None of the three attempts created the month.
        mvc.perform(get(PATH + "/" + month))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MONTHLY_EXPENSE_NOT_FOUND"));
    }

    @Test
    @DisplayName("§B — a month that is not a month is 400 INVALID_EXPENSE_MONTH, with a usable code")
    void malformedMonthIsRejectedWithItsOwnCode() throws Exception {
        mvc.perform(get(PATH + "/2016-13"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EXPENSE_MONTH"));
        mvc.perform(get(PATH + "/not-a-month"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EXPENSE_MONTH"));
        mvc.perform(put(PATH + "/2016-00")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("100000", "[]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EXPENSE_MONTH"));
        // from after to is the same error (§B).
        mvc.perform(get(PATH).param("from", "2016-05").param("to", "2016-03"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EXPENSE_MONTH"));
        // More than 36 months in one list has its own code.
        mvc.perform(get(PATH).param("from", "2010-01").param("to", "2016-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EXPENSE_RANGE_TOO_BROAD"));
    }
}
