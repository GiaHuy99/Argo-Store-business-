package com.agrostore.debt.config;

import com.agrostore.customers.api.dto.CustomerRequest;
import com.agrostore.customers.api.dto.CustomerResponse;
import com.agrostore.customers.repository.CustomerRepository;
import com.agrostore.customers.service.ICustomerService;
import com.agrostore.debt.api.dto.CreateInterestWaiverRequest;
import com.agrostore.debt.api.dto.CreatePaymentRequest;
import com.agrostore.debt.api.dto.OpeningBalanceRequest;
import com.agrostore.debt.persistence.PaymentMethod;
import com.agrostore.debt.persistence.WaiverScope;
import com.agrostore.debt.service.IDebtPaymentService;
import com.agrostore.debt.service.IInterestAccrualService;
import com.agrostore.debt.service.IInterestWaiverService;
import com.agrostore.debt.service.IOpeningBalanceService;
import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.PackagingUnitResponse;
import com.agrostore.inventory.api.dto.ProductResponse;
import com.agrostore.inventory.api.dto.SaleLineItemRequest;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import com.agrostore.inventory.service.IPackagingUnitService;
import com.agrostore.inventory.service.IProductService;
import com.agrostore.inventory.service.ISaleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.agrostore.debt.service.CurrentActor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * Demo data for Module 3 (DEBT-01…13). Runs after {@code InventoryDataInitializer} (order 2)
 * because the credit sales need products in stock, and is idempotent: it does nothing when
 * any customer already exists.
 *
 * <p>Everything is written through the real services, so the ledger, the balance caches and
 * {@code /debt/reconcile} are consistent by construction — no hand-written SQL.
 *
 * <p>Covers: a customer with an explicit grace of 0 and one with 30 (never a silent default,
 * D7), a credit sale left fully unpaid, a partially paid sale, a sale settled by a payment, a
 * debt past due with real accrued interest, a customer holding store credit (D17) and one
 * active interest waiver (D19).
 */
/*
 * MEDIUM-7 / MEDIUM-S8: this is the first initializer that creates money *owed*, and
 * `customerRepository.count() > 0` is not a safeguard — a fresh production database is exactly
 * the state in which it fires, and everything it writes goes through the real services into the
 * append-only ledger (D4), where it cannot be removed. It now needs an explicit opt-in and is
 * refused under the prod profile outright.
 */
@Component
@Order(3)
@Profile("!prod")
@ConditionalOnProperty(name = "agrostore.demo-data", havingValue = "true")
public class DebtDataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DebtDataInitializer.class);

    private final CustomerRepository customerRepository;
    private final ICustomerService customerService;
    private final IProductService productService;
    private final IPackagingUnitService packagingUnitService;
    private final ISaleService saleService;
    private final IDebtPaymentService paymentService;
    private final IOpeningBalanceService openingBalanceService;
    private final IInterestAccrualService accrualService;
    private final IInterestWaiverService waiverService;
    private final CurrentActor currentActor;
    private final Clock clock;

    public DebtDataInitializer(CustomerRepository customerRepository,
                               ICustomerService customerService,
                               IProductService productService,
                               IPackagingUnitService packagingUnitService,
                               ISaleService saleService,
                               IDebtPaymentService paymentService,
                               IOpeningBalanceService openingBalanceService,
                               IInterestAccrualService accrualService,
                               IInterestWaiverService waiverService,
                               CurrentActor currentActor,
                               Clock clock) {
        this.customerRepository = customerRepository;
        this.customerService = customerService;
        this.productService = productService;
        this.packagingUnitService = packagingUnitService;
        this.saleService = saleService;
        this.paymentService = paymentService;
        this.openingBalanceService = openingBalanceService;
        this.accrualService = accrualService;
        this.waiverService = waiverService;
        this.currentActor = currentActor;
        this.clock = clock;
    }

    @Override
    public void run(String... args) {
        if (customerRepository.count() > 0) {
            return;
        }
        log.warn("debt_demo_data_seeding: writing demo farmers, credit sales and an opening "
                + "balance into the ledger (agrostore.demo-data=true)");
        // HIGH-S4: the seeder has no request context, so it names itself instead of being
        // recorded as nobody.
        currentActor.runAs(CurrentActor.DEMO_SEEDER, () -> seed());
    }

    private void seed() {
        LocalDate today = LocalDate.now(clock);

        // ── The farmers ───────────────────────────────────────────────────────
        // D7: the grace period is always typed in. 0 = interest from the day after the sale.
        Long noGrace = customer("Nguyễn Văn Bảy", "0901000001", "20000000.00", "2.00", 0,
                "Mua nợ theo vụ, không có thời gian miễn lãi");
        Long thirtyDays = customer("Trần Thị Hoa", "0901000002", "30000000.00", "1.50", 30,
                "Khách quen, được 30 ngày miễn lãi");
        Long partialPayer = customer("Lê Văn Tám", "0901000003", "15000000.00", "2.00", 7, null);
        Long settledPayer = customer("Phạm Thị Lan", "0901000004", "10000000.00", "1.80", 15, null);
        Long creditHolder = customer("Võ Văn Dư", "0901000005", "5000000.00", "0.00", 0,
                "Trả dư tiền, còn tiền dư ở quán");

        // ── DEBT-01: credit sales ─────────────────────────────────────────────
        SaleLineItemRequest rice = line("Gạo ST25", "5");
        SaleLineItemRequest fertilizer = line("Phân bón lá Yogen 25-5-5", "4");

        // fully unpaid: amountPaid = 0 → the whole sale becomes debt
        SaleTransactionResponse unpaid = saleService.create(new CreateSaleRequest(
                List.of(rice), thirtyDays, BigDecimal.ZERO, PaymentMethod.CASH, null, null));

        // partially paid: 200 000 handed over, the rest on credit
        SaleTransactionResponse partial = saleService.create(new CreateSaleRequest(
                List.of(rice, fertilizer), partialPayer, new BigDecimal("200000.00"),
                PaymentMethod.CASH, null, null));

        // settled by a payment: all on credit, then paid in full
        SaleTransactionResponse toSettle = saleService.create(new CreateSaleRequest(
                List.of(fertilizer), settledPayer, BigDecimal.ZERO, PaymentMethod.CASH, null, null));
        paymentService.record(new CreatePaymentRequest(settledPayer, toSettle.debtAmount(),
                today, PaymentMethod.TRANSFER, "Chuyển khoản trả hết nợ", false), null);

        // ── DEBT-09 + DEBT-06: an old debt, past due, with real accrued interest ──
        openingBalanceService.create(noGrace, new OpeningBalanceRequest(
                new BigDecimal("3000000.00"), today.minusDays(75), today.minusDays(75),
                "Nợ cũ trong sổ tay, chuyển vào hệ thống"), null);
        // the nightly job, run once for this customer: 75 days of interest at 2 %/month
        accrualService.accrueForCustomer(noGrace, today);

        // ── DEBT-03 + D17: a customer holding store credit ────────────────────
        openingBalanceService.create(creditHolder, new OpeningBalanceRequest(
                new BigDecimal("300000.00"), today, today, "Nợ phân bón"), null);
        paymentService.record(new CreatePaymentRequest(creditHolder, new BigDecimal("500000.00"),
                today, PaymentMethod.CASH, "Trả 500.000, dư 200.000 giữ lại quán", true), null);

        // ── DEBT-13: one active waiver (forward-looking, nothing to write off) ──
        waiverService.create(new CreateInterestWaiverRequest(WaiverScope.CUSTOMER, noGrace, null,
                today, today.plusDays(30), "Mất mùa do mưa bão, miễn lãi một tháng",
                Boolean.FALSE, null), null);

        log.info("debt_demo_data_seeded unpaidSaleId={} partialSaleId={} settledSaleId={} "
                        + "customers=[{}, {}, {}, {}, {}]",
                unpaid.id(), partial.id(), toSettle.id(), noGrace, thirtyDays, partialPayer,
                settledPayer, creditHolder);
    }

    private Long customer(String name, String phone, String creditLimit, String monthlyRate,
                          int graceDays, String notes) {
        CustomerResponse created = customerService.create(new CustomerRequest(name, phone, null,
                new BigDecimal(creditLimit), new BigDecimal(monthlyRate), graceDays, notes,
                Boolean.TRUE));
        return created.id();
    }

    /** One sale line of a seeded product, using its default packaging unit. */
    private SaleLineItemRequest line(String productName, String qty) {
        ProductResponse product = productService.search(productName, Pageable.unpaged())
                .getContent().stream()
                .filter(p -> p.name().equals(productName))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Demo product missing, seed the inventory first: " + productName));
        List<PackagingUnitResponse> units = packagingUnitService.findByProduct(product.id());
        PackagingUnitResponse unit = units.stream()
                .filter(PackagingUnitResponse::isDefault)
                .findFirst()
                .orElseGet(() -> units.stream()
                        .min(Comparator.comparing(PackagingUnitResponse::conversionFactor))
                        .orElseThrow(() -> new IllegalStateException(
                                "Demo product has no packaging unit: " + productName)));
        return new SaleLineItemRequest(product.id(), unit.id(), new BigDecimal(qty));
    }
}
