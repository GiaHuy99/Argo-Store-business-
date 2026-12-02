package com.agrostore.reports.service;

import com.agrostore.expenses.service.IMonthlyExpenseQueryService;
import com.agrostore.expenses.service.MonthlyExpenseTotals;
import com.agrostore.reports.api.dto.AccruedProfitDto;
import com.agrostore.reports.api.dto.CategoryProfitRow;
import com.agrostore.reports.api.dto.CustomerProfitRow;
import com.agrostore.reports.api.dto.ProductProfitRow;
import com.agrostore.reports.api.dto.SeasonCropSpanDto;
import com.agrostore.reports.api.dto.SeasonProfitResponse;
import com.agrostore.reports.api.dto.InterestFiguresDto;
import com.agrostore.reports.api.dto.LossFiguresDto;
import com.agrostore.reports.api.dto.MonthlyExpenseFigureDto;
import com.agrostore.reports.api.dto.OperatingExpensesDto;
import com.agrostore.reports.api.dto.ProfitSummaryResponse;
import com.agrostore.reports.api.dto.RealizedProfitDto;
import com.agrostore.reports.config.ReportsProperties;
import com.agrostore.reports.domain.CropSeasonSpan;
import com.agrostore.reports.domain.ProfitMath;
import com.agrostore.reports.domain.ReportPeriod;
import com.agrostore.reports.exception.InvalidReportSortException;
import com.agrostore.reports.exception.ReportCustomerNotFoundException;
import com.agrostore.reports.repository.AccruedSalesView;
import com.agrostore.reports.repository.CategoryProfitView;
import com.agrostore.reports.repository.CustomerCropView;
import com.agrostore.reports.repository.CustomerProfitView;
import com.agrostore.reports.repository.GraceGrantedView;
import com.agrostore.reports.repository.InterestCollectedView;
import com.agrostore.reports.repository.LedgerFiguresView;
import com.agrostore.reports.repository.ProductProfitView;
import com.agrostore.reports.repository.ProfitDimensionRepository;
import com.agrostore.reports.repository.ProfitSummaryRepository;
import com.agrostore.reports.repository.RealizedSalesView;
import com.agrostore.reports.repository.ReturnedSalesView;
import com.agrostore.system.api.PageResponse;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Assembles TRD §6.2 out of the native aggregates. All arithmetic here is {@link BigDecimal} at
 * scale 2; the per-line rounding already happened in SQL (§6.4, D-F3).
 */
@Service
@Transactional(readOnly = true)
public class ProfitReportServiceImpl implements IProfitReportService {

    /** FIN-10: turns the configured allowance rate into the percentage the UI labels with. */
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final ProfitSummaryRepository repository;
    private final ProfitDimensionRepository dimensions;
    private final ReportsProperties properties;
    private final Clock clock;
    private final IMonthlyExpenseQueryService expenses;

    public ProfitReportServiceImpl(ProfitSummaryRepository repository,
                                   ProfitDimensionRepository dimensions,
                                   ReportsProperties properties,
                                   Clock clock,
                                   IMonthlyExpenseQueryService expenses) {
        this.repository = repository;
        this.dimensions = dimensions;
        this.properties = properties;
        this.clock = clock;
        this.expenses = expenses;
    }

    @Override
    public ProfitSummaryResponse profitSummary(LocalDate from, LocalDate to) {
        ReportPeriod period = ReportPeriod.resolve(from, to, LocalDate.now(clock), properties.maxRangeDays());

        // Both of these are deliberately WHERE-less all-time scans (§6.2 needs the lifetime
        // receivable), so each is read exactly once per request and the view handed down rather
        // than queried again by the accrued, interest and loss blocks.
        LedgerFiguresView ledger = repository.sumLedgerFigures(period.startInclusive(), period.endExclusive());
        InterestCollectedView collected = repository.sumInterestCollected(period.from(), period.to());

        AccruedProfitDto accrued = accrued(period, collected);
        LossFiguresDto losses = losses(period, accrued.refunds(), ledger);

        BigDecimal netProfitAfterLosses = ProfitMath.money(accrued.netProfit()
                .subtract(losses.shrinkageCost())
                .subtract(losses.principalWrittenOff()));

        // FIN-10 — a separate block alongside the four above, never inside them: every figure in
        // the accrued, realized, interest and loss blocks and netProfitAfterLosses itself is a
        // published contract value and must keep reading exactly as it did before (plan §4).
        OperatingExpensesDto operating = operating(period, accrued.netRevenue());
        BigDecimal netProfitForMonth = ProfitMath.netProfitForMonth(
                accrued.netRevenue(), accrued.netCogs(),
                operating.otherExpenses(), operating.revenueAllowanceLoss(),
                operating.electricityCost());

        return new ProfitSummaryResponse(
                period.from(),
                period.to(),
                accrued,
                realized(period, accrued.interestCollected()),
                interest(period, ledger, collected),
                losses,
                netProfitAfterLosses,
                operating,
                netProfitForMonth);
    }

    /**
     * FIN-10 (D-X5, D-X8, contract §E): the operating-expense block, read through the read-only
     * port {@link IMonthlyExpenseQueryService} so {@code reports} still owns no table, no
     * migration and no write path.
     *
     * <p>Monthly bills are never pro-rated by days: every calendar month the period touches
     * contributes its whole figures. {@code monthsCovered} is therefore counted from the
     * <b>period</b>, not from the port's {@code monthsWithData} — a month with no expense record
     * is still a month the report covers, and saying "2 months covered" when one of them has no
     * electricity row yet is the honest answer.
     *
     * @param netRevenue the accrued column's own {@code netRevenue}, passed in rather than
     *                   recomputed: the allowance must be a percentage of the very figure the
     *                   dashboard prints above it
     */
    private OperatingExpensesDto operating(ReportPeriod period, BigDecimal netRevenue) {
        YearMonth firstMonth = YearMonth.from(period.from());
        YearMonth lastMonth = YearMonth.from(period.to());
        MonthlyExpenseTotals totals = expenses.totalsFor(firstMonth, lastMonth);

        int monthsCovered = (int) ChronoUnit.MONTHS.between(firstMonth, lastMonth) + 1;
        boolean coversWholeMonths = period.from().equals(firstMonth.atDay(1))
                && period.to().equals(lastMonth.atEndOfMonth());

        BigDecimal rate = properties.revenueAllowanceRate();
        return new OperatingExpensesDto(
                ProfitMath.money(totals.electricityCost()),
                ProfitMath.money(totals.otherExpenses()),
                ProfitMath.revenueAllowanceLoss(netRevenue, rate),
                ProfitMath.money(rate.multiply(HUNDRED)),
                monthsCovered,
                monthsCovered == 1,
                coversWholeMonths,
                totals.months().stream()
                        .map(ProfitReportServiceImpl::monthlyExpenseFigure)
                        .toList());
    }

    private static MonthlyExpenseFigureDto monthlyExpenseFigure(
            MonthlyExpenseTotals.MonthlyExpenseFigure figure) {
        return new MonthlyExpenseFigureDto(
                figure.month().toString(),
                ProfitMath.money(figure.electricityCost()),
                ProfitMath.money(figure.otherExpenses()));
    }

    private AccruedProfitDto accrued(ReportPeriod period, InterestCollectedView collected) {
        AccruedSalesView sales = repository.sumAccruedSales(period.startInclusive(), period.endExclusive());
        ReturnedSalesView returns = repository.sumReturns(period.startInclusive(), period.endExclusive());

        BigDecimal grossRevenue = ProfitMath.money(sales.getGrossRevenue());
        BigDecimal refunds = ProfitMath.money(returns.getRefunds());
        BigDecimal netRevenue = ProfitMath.money(grossRevenue.subtract(refunds));

        BigDecimal grossCogs = ProfitMath.money(sales.getGrossCogs());
        BigDecimal cogsReversed = ProfitMath.money(returns.getCogsReversed());
        BigDecimal netCogs = ProfitMath.money(grossCogs.subtract(cogsReversed));

        BigDecimal salesProfit = ProfitMath.money(netRevenue.subtract(netCogs));
        BigDecimal interestCollected = ProfitMath.money(collected.getInPeriod());
        BigDecimal netProfit = ProfitMath.money(salesProfit.add(interestCollected));

        return new AccruedProfitDto(
                grossRevenue, refunds, netRevenue,
                grossCogs, cogsReversed, netCogs,
                salesProfit, interestCollected, netProfit,
                // D-F9: a GOODS margin — salesProfit over netRevenue, interest deliberately out of
                // the numerator. §6.3 repeats the identical interest figure in both columns while
                // the denominators differ, so including it makes FIN-04's "realized margin % =
                // accrued margin %" arithmetically impossible. null (never 0) at zero revenue.
                ProfitMath.marginPercent(salesProfit, netRevenue));
    }

    /**
     * The cash-realized column of §6.2 (FIN-04, <b>D-F5c</b>, which supersedes D-F5/a/b entirely).
     *
     * <p>The rule is one sentence: <b>realized revenue of a sale is the net cash actually received
     * against it</b>. Revenue is money, so nothing is apportioned — the three dated cash events of
     * a sale (settlement at the counter, each debt-payment allocation, minus the cash part of each
     * return) are simply summed inside the period. Only the <b>cost</b> is apportioned, at each
     * event's own date, by that sale's {@code netCogs / netRevenue} as it stood then; that is what
     * makes the realized margin percentage equal the accrued one structurally rather than by
     * enforcement, and it keeps a closed period reproducible.
     *
     * <p>The ratios that produced three rounds of defects — {@code cashShare}, {@code debtShare}
     * and {@code principal_paid / principal_amount} — are gone, and with them the whole class of
     * bug where a return credited against outstanding debt (DEBT-08) understated the month.
     *
     * <p>Principal recovered on opening balances stays on its own line and nowhere else: no
     * revenue and no cost exist behind an opening balance (TRD §6.7 item 1).
     *
     * @param interestCollected the accrued column's own figure, passed in rather than queried
     *                          again: interest has a single recognition basis, so both columns
     *                          must show the identical value (D-F6, §6.3)
     */
    private RealizedProfitDto realized(ReportPeriod period, BigDecimal interestCollected) {
        RealizedSalesView cash = repository.sumRealizedCashEvents(
                period.from(), period.to(), period.startInclusive(), period.endExclusive());

        BigDecimal realizedRevenue = ProfitMath.money(cash.getRealizedRevenue());
        BigDecimal realizedCogs = ProfitMath.money(cash.getRealizedCogs());

        BigDecimal realizedSalesProfit = ProfitMath.money(realizedRevenue.subtract(realizedCogs));
        BigDecimal recoveredOpeningBalance = ProfitMath.money(
                repository.sumRecoveredOpeningBalance(period.from(), period.to()));
        BigDecimal netProfit = ProfitMath.money(realizedSalesProfit.add(interestCollected));

        return new RealizedProfitDto(
                realizedRevenue, realizedCogs, realizedSalesProfit,
                recoveredOpeningBalance, interestCollected, netProfit,
                // D-F9: the goods margin of the realized column, the mirror of the accrued one —
                // realizedSalesProfit over realizedRevenue, no interest in the numerator.
                ProfitMath.marginPercent(realizedSalesProfit, realizedRevenue));
    }

    private InterestFiguresDto interest(ReportPeriod period, LedgerFiguresView ledger,
                                        InterestCollectedView collected) {
        GraceGrantedView grace = repository.sumGraceGranted(period.from(), period.to());

        // Receivable is a lifetime balance, never a period one (§6.2).
        BigDecimal receivable = ProfitMath.money(ProfitMath.money(ledger.getInterestAccruedAllTime())
                .subtract(ProfitMath.money(collected.getAllTime()))
                .subtract(ProfitMath.money(ledger.getInterestWrittenOffAllTime())));

        return new InterestFiguresDto(
                ProfitMath.money(ledger.getInterestAccrued()),
                ProfitMath.money(collected.getInPeriod()),
                ProfitMath.money(ledger.getInterestWrittenOff()),
                ProfitMath.money(repository.sumInterestWaived(period.from(), period.to())),
                grace.getGraceDaysGranted() == null ? 0L : grace.getGraceDaysGranted(),
                ProfitMath.money(grace.getGraceValueEstimate()),
                true,
                receivable);
    }

    private LossFiguresDto losses(ReportPeriod period, BigDecimal refunds, LedgerFiguresView ledger) {
        return new LossFiguresDto(
                ProfitMath.money(repository.sumShrinkageCost(period.startInclusive(), period.endExclusive())),
                ProfitMath.money(ledger.getPrincipalWrittenOff()),
                refunds);
    }

    // ---------------------------------------------------------------- FIN-08 dimensions (B3)

    /**
     * Sort whitelists. The dimension rows are sorted in Java, not in SQL: {@code margin} and
     * {@code marginPercent} are derived values, and a native query cannot be given a Pageable
     * sort on a derived column without concatenating the column name into the statement — which
     * is also why no caller-supplied string ever reaches a query. An unknown field is a 400
     * naming the field and the accepted ones, not a silently different ordering.
     */
    private static final Map<String, Comparator<ProductProfitRow>> PRODUCT_SORTS = Map.of(
            "margin", Comparator.comparing(ProductProfitRow::margin),
            "revenue", Comparator.comparing(ProductProfitRow::revenue),
            "cogs", Comparator.comparing(ProductProfitRow::cogs),
            "baseQtySold", Comparator.comparing(ProductProfitRow::baseQtySold),
            "returnedQty", Comparator.comparing(ProductProfitRow::returnedQty),
            "refundAmount", Comparator.comparing(ProductProfitRow::refundAmount),
            "productName", Comparator.comparing(ProductProfitRow::productName,
                    Comparator.nullsLast(Comparator.naturalOrder())),
            "marginPercent", Comparator.comparing(ProductProfitRow::marginPercent,
                    Comparator.nullsLast(Comparator.naturalOrder())));

    private static final Map<String, Comparator<CustomerProfitRow>> CUSTOMER_SORTS = Map.of(
            "totalContribution", Comparator.comparing(CustomerProfitRow::totalContribution),
            "goodsMargin", Comparator.comparing(CustomerProfitRow::goodsMargin),
            "revenue", Comparator.comparing(CustomerProfitRow::revenue),
            "cogs", Comparator.comparing(CustomerProfitRow::cogs),
            "interestPaid", Comparator.comparing(CustomerProfitRow::interestPaid),
            "outstandingPrincipal", Comparator.comparing(CustomerProfitRow::outstandingPrincipal),
            "outstandingInterest", Comparator.comparing(CustomerProfitRow::outstandingInterest),
            "fullName", Comparator.comparing(CustomerProfitRow::fullName,
                    Comparator.nullsLast(Comparator.naturalOrder())));

    @Override
    public PageResponse<ProductProfitRow> byProduct(LocalDate from, LocalDate to, String categoryId,
                                                    int page, int size, String sort) {
        ReportPeriod period = period(from, to);
        String category = categoryId == null ? "" : categoryId.trim();

        List<ProductProfitRow> rows = dimensions
                .byProduct(period.startInclusive(), period.endExclusive(), category)
                .stream()
                .map(ProfitReportServiceImpl::productRow)
                .sorted(ordering(sort, "margin", PRODUCT_SORTS,
                        Comparator.comparing(ProductProfitRow::productId)))
                .toList();
        return pageOf(rows, page, size);
    }

    @Override
    public List<CategoryProfitRow> byCategory(LocalDate from, LocalDate to) {
        ReportPeriod period = period(from, to);
        return dimensions.byCategory(period.startInclusive(), period.endExclusive()).stream()
                .map(ProfitReportServiceImpl::categoryRow)
                .sorted(Comparator.comparing(CategoryProfitRow::margin).reversed()
                        .thenComparing(CategoryProfitRow::category,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    @Override
    public PageResponse<CustomerProfitRow> byCustomer(LocalDate from, LocalDate to,
                                                       int page, int size, String sort) {
        ReportPeriod period = period(from, to);
        List<CustomerProfitRow> rows = customerRows(period, 0L).stream()
                .sorted(ordering(sort, "totalContribution", CUSTOMER_SORTS,
                        Comparator.comparing(CustomerProfitRow::customerId)))
                .toList();
        return pageOf(rows, page, size);
    }

    @Override
    public SeasonProfitResponse bySeason(long customerId, Integer year) {
        int reportYear = year != null ? year : LocalDate.now(clock).getYear();
        String fullName = dimensions.customerName(customerId).stream().findFirst()
                .orElseThrow(() -> new ReportCustomerNotFoundException(customerId));

        List<CustomerCropView> crops = dimensions.cropsOf(customerId);
        List<CropSeasonSpan> spans = crops.stream()
                .map(c -> CropSeasonSpan.of(reportYear, c.getPlantingMonth(), c.getExpectedHarvestMonth()))
                .toList();
        // Throws INVALID_REPORT_RANGE when the customer has no crop row: without one there is no
        // season to report, and guessing a calendar year instead would be a different report.
        CropSeasonSpan season = CropSeasonSpan.widest(spans);

        // A derived span is still a span: it obeys max-range-days exactly as a hand-typed one does
        // (several crops months apart can easily exceed it, and that is a 400, not a slow page).
        ReportPeriod period = period(season.from(), season.to());

        List<SeasonCropSpanDto> cropDtos = crops.stream()
                .map(c -> {
                    CropSeasonSpan span = CropSeasonSpan.of(reportYear,
                            c.getPlantingMonth(), c.getExpectedHarvestMonth());
                    return new SeasonCropSpanDto(c.getCropType(), span.plantingMonth(),
                            span.expectedHarvestMonth(), span.from(), span.to(),
                            span.crossesYearBoundary());
                })
                .toList();

        CustomerProfitRow figures = customerRows(period, customerId).stream().findFirst()
                .orElseGet(() -> emptyCustomerRow(customerId, fullName));

        return new SeasonProfitResponse(customerId, fullName, reportYear,
                period.from(), period.to(), season.crossesYearBoundary(),
                crops.size(), crops.size() > 1, cropDtos, figures);
    }

    private ReportPeriod period(LocalDate from, LocalDate to) {
        return ReportPeriod.resolve(from, to, LocalDate.now(clock), properties.maxRangeDays());
    }

    private List<CustomerProfitRow> customerRows(ReportPeriod period, long customerId) {
        return dimensions.byCustomer(period.startInclusive(), period.endExclusive(),
                        period.from(), period.to(), customerId).stream()
                .map(ProfitReportServiceImpl::customerRow)
                .toList();
    }

    private static ProductProfitRow productRow(ProductProfitView view) {
        BigDecimal revenue = ProfitMath.money(view.getRevenue());
        BigDecimal cogs = ProfitMath.money(view.getCogs());
        BigDecimal margin = ProfitMath.money(revenue.subtract(cogs));
        return new ProductProfitRow(
                view.getProductId(), view.getProductName(), view.getCategory(),
                ProfitMath.quantity(view.getBaseQtySold()),
                revenue, cogs, margin,
                ProfitMath.marginPercent(margin, revenue),
                ProfitMath.quantity(view.getReturnedQty()),
                ProfitMath.money(view.getRefundAmount()));
    }

    private static CategoryProfitRow categoryRow(CategoryProfitView view) {
        BigDecimal revenue = ProfitMath.money(view.getRevenue());
        BigDecimal cogs = ProfitMath.money(view.getCogs());
        BigDecimal margin = ProfitMath.money(revenue.subtract(cogs));
        return new CategoryProfitRow(
                view.getCategory(),
                view.getProductCount() == null ? 0L : view.getProductCount(),
                ProfitMath.quantity(view.getBaseQtySold()),
                revenue, cogs, margin,
                ProfitMath.marginPercent(margin, revenue),
                ProfitMath.quantity(view.getReturnedQty()),
                ProfitMath.money(view.getRefundAmount()));
    }

    private static CustomerProfitRow customerRow(CustomerProfitView view) {
        BigDecimal revenue = ProfitMath.money(view.getRevenue());
        BigDecimal cogs = ProfitMath.money(view.getCogs());
        BigDecimal goodsMargin = ProfitMath.money(revenue.subtract(cogs));
        BigDecimal interestPaid = ProfitMath.money(view.getInterestPaid());
        return new CustomerProfitRow(
                view.getCustomerId(), view.getFullName(),
                revenue, cogs, goodsMargin, interestPaid,
                ProfitMath.money(goodsMargin.add(interestPaid)),
                ProfitMath.money(view.getOutstandingPrincipal()),
                ProfitMath.money(view.getOutstandingInterest()),
                view.getOverdueSince());
    }

    private static CustomerProfitRow emptyCustomerRow(long customerId, String fullName) {
        return new CustomerProfitRow(customerId, fullName,
                ProfitMath.ZERO, ProfitMath.ZERO, ProfitMath.ZERO, ProfitMath.ZERO,
                ProfitMath.ZERO, ProfitMath.ZERO, ProfitMath.ZERO, null);
    }

    /**
     * {@code field,asc|desc} with a whitelist. Direction defaults to {@code desc}: every one of
     * these reports is read top-down ("which goods are worth stocking", "which customer
     * contributes most"). The tie-break by id keeps paging stable and the output reproducible
     * (§6.6 invariant 1).
     */
    private static <T> Comparator<T> ordering(String sort, String defaultField,
                                              Map<String, Comparator<T>> whitelist,
                                              Comparator<T> tieBreak) {
        String field = defaultField;
        boolean ascending = false;
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String requested = parts[0].trim();
            if (!requested.isEmpty()) {
                if (!whitelist.containsKey(requested)) {
                    throw new InvalidReportSortException(requested, whitelist.keySet());
                }
                field = requested;
            }
            if (parts.length > 1) {
                ascending = "asc".equalsIgnoreCase(parts[1].trim());
            }
        }
        Comparator<T> comparator = whitelist.get(field);
        return (ascending ? comparator : comparator.reversed()).thenComparing(tieBreak);
    }

    /** Paging applied to an already sorted list, wrapped in the project's existing PageResponse. */
    private static <T> PageResponse<T> pageOf(List<T> rows, int page, int size) {
        int total = rows.size();
        int start = Math.min((long) page * size >= total ? total : page * size, total);
        int end = Math.min(start + size, total);
        return PageResponse.from(new PageImpl<>(rows.subList(start, end), PageRequest.of(page, size), total));
    }
}
