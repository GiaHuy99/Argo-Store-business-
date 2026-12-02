package com.agrostore.inventory.config;

import com.agrostore.inventory.api.dto.*;
import com.agrostore.inventory.persistence.BaseUnit;
import com.agrostore.inventory.persistence.SaleMode;
import com.agrostore.inventory.repository.ProductRepository;
import com.agrostore.inventory.service.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * Seeds the inventory module with realistic agricultural store data covering:
 *   - Case Study A: Rice & Grain Products  (BaseUnit = GRAM)
 *   - Case Study B: Liquid Agrochemicals   (BaseUnit = MILLILITER)
 *   - Case Study C: Seeds & Planting Units (BaseUnit = PIECE)
 *   - Case Study D: Farm Tools             (BaseUnit = PIECE)
 *
 * Also seeds stock receipts (WAC computed by service), three sale transactions,
 * and one partial return to exercise all core inventory flows.
 *
 * INV-06: Gạo ST25, Phân bón lá Yogen and Phân bón NPK are sold by measure (PARTIAL) with Kg / ml
 * measure units; all other products are WHOLE_UNIT. Received packages arrive sealed.
 *
 * Runs after DataInitializer (order 2). Idempotent: skips if any product already exists.
 */
@Component
@Order(2)
public class InventoryDataInitializer implements CommandLineRunner {

    private final IProductService        productService;
    private final IPackagingUnitService  packagingUnitService;
    private final IStockReceiptService   stockReceiptService;
    private final ISaleService           saleService;
    private final IReturnService         returnService;
    private final ProductRepository      productRepository;

    public InventoryDataInitializer(
            IProductService productService,
            IPackagingUnitService packagingUnitService,
            IStockReceiptService stockReceiptService,
            ISaleService saleService,
            IReturnService returnService,
            ProductRepository productRepository) {
        this.productService       = productService;
        this.packagingUnitService = packagingUnitService;
        this.stockReceiptService  = stockReceiptService;
        this.saleService          = saleService;
        this.returnService        = returnService;
        this.productRepository    = productRepository;
    }

    @Override
    public void run(String... args) {
        if (productRepository.count() > 0) {
            return;
        }

        // ── Case Study A: Rice & Grain Products ───────────────────────────────
        seedGaoST25();
        seedGaoNepBac();
        seedGaoLut();

        // ── Case Study B: Liquid Agrochemicals ────────────────────────────────
        seedPhanBonLa();
        seedPhanBonNPK();
        seedThuocTruSau();
        seedThuocDietCo();

        // ── Case Study C: Seeds ───────────────────────────────────────────────
        seedHatGiongDuaHau();
        seedHatGiongCaChua();

        // ── Case Study D: Farm Tools ──────────────────────────────────────────
        seedCuocBan();
        seedXengCan();

        // ── Sale transactions covering each case study ────────────────────────
        seedSaleTransactions();
    }

    // ── Case Study A: Rice & Grain Products ─────────────────────────────────

    private void seedGaoST25() {
        ProductResponse p = productService.create(new ProductRequest(
                "Gạo ST25",
                "Gạo",
                "Hạt gạo",
                BaseUnit.GRAM,
                SaleMode.PARTIAL,
                "Gạo đặc sản ST25, hạt dài bóng, cơm dẻo thơm, đạt giải gạo ngon nhất thế giới 2019"
        ));
        Long pid = p.id();

        // Packaging units: 500g, 1kg, 5kg (default), 25kg
        packagingUnitService.create(pid, partialPkg("Túi 500g", bd("500"), bd("8500"), bd("9500"), false));
        packagingUnitService.create(pid, partialPkg("Túi 1kg", bd("1000"), bd("16500"), bd("18500"), false));
        PackagingUnitResponse pku5kg = packagingUnitService.create(pid, partialPkg("Túi 5kg", bd("5000"), bd("80000"), bd("90000"), true));
        PackagingUnitResponse pku25kg = packagingUnitService.create(pid, partialPkg("Bao 25kg", bd("25000"), bd("380000"), bd("430000"), false));

        // Loose rice sold by the kilogram (measure unit, partial price only)
        packagingUnitService.create(pid, measure("Kg", bd("1000"), bd("19000"), bd("0.1")));

        // Receipt 1: 20 bags × 5kg @ 65,000đ/bag → 100,000g into stock, 2,000g shrinkage recorded
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku5kg.id(), bd("20"), bd("65000"),
                "Nhập từ HTX Nông nghiệp Sóc Trăng lần 1"));

        // Receipt 2: 4 bales × 25kg @ 310,000đ/bag → 100,000g into stock
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku25kg.id(), bd("4"), bd("310000"),
                "Nhập từ HTX Nông nghiệp Sóc Trăng lần 2"));
    }

    private void seedGaoNepBac() {
        ProductResponse p = productService.create(new ProductRequest(
                "Gạo nếp Bắc",
                "Gạo",
                "Hạt nếp",
                BaseUnit.GRAM,
                SaleMode.WHOLE_UNIT,
                "Gạo nếp Bắc hạt tròn, dẻo thơm, dùng làm xôi và bánh truyền thống"
        ));
        Long pid = p.id();

        packagingUnitService.create(pid, pkg("Túi 1kg", bd("1000"), bd("22000"), bd("25000"), false));
        PackagingUnitResponse pku5kg = packagingUnitService.create(pid, pkg("Túi 5kg", bd("5000"), bd("108000"), bd("120000"), true));

        // Receipt: 15 bags × 5kg @ 95,000đ/bag → full quantity into stock (2% shrinkage recorded separately)
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku5kg.id(), bd("15"), bd("95000"),
                "Nhập từ nhà cung cấp Thái Bình"));
    }

    private void seedGaoLut() {
        ProductResponse p = productService.create(new ProductRequest(
                "Gạo lứt đỏ hữu cơ",
                "Gạo",
                "Gạo lứt",
                BaseUnit.GRAM,
                SaleMode.WHOLE_UNIT,
                "Gạo lứt đỏ hữu cơ, giàu chất xơ và vitamin B, tốt cho sức khỏe tim mạch"
        ));
        Long pid = p.id();

        PackagingUnitResponse pku500g = packagingUnitService.create(pid, pkg("Túi 500g", bd("500"), bd("16000"), bd("18000"), false));
        packagingUnitService.create(pid, pkg("Túi 1kg", bd("1000"), bd("30000"), bd("34000"), true));
        PackagingUnitResponse pku5kg = packagingUnitService.create(pid, pkg("Túi 5kg", bd("5000"), bd("145000"), bd("165000"), false));

        // Receipt 1: 50 bags × 500g @ 14,000đ/bag → full quantity into stock (2% shrinkage recorded separately)
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku500g.id(), bd("50"), bd("14000"),
                "Nhập từ trang trại hữu cơ Đà Lạt"));

        // Receipt 2: 10 bags × 5kg @ 130,000đ/bag → full quantity into stock (2% shrinkage recorded separately)
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku5kg.id(), bd("10"), bd("130000"),
                "Nhập bổ sung lô hữu cơ"));
    }

    // ── Case Study B: Liquid Agrochemicals ──────────────────────────────────

    private void seedPhanBonLa() {
        ProductResponse p = productService.create(new ProductRequest(
                "Phân bón lá Yogen 25-5-5",
                "Phân bón",
                "Phân bón lá",
                BaseUnit.MILLILITER,
                SaleMode.PARTIAL,
                "Phân bón lá cao cấp, kích thích sinh trưởng và ra lá non, tỷ lệ N-P-K 25-5-5"
        ));
        Long pid = p.id();

        PackagingUnitResponse pku100ml = packagingUnitService.create(pid, partialPkg("Chai 100ml", bd("100"), bd("12000"), bd("14000"), true));
        packagingUnitService.create(pid, partialPkg("Chai 500ml", bd("500"), bd("55000"), bd("65000"), false));
        packagingUnitService.create(pid, partialPkg("Can 1 lít", bd("1000"), bd("100000"), bd("120000"), false));

        // Loose liquid sold by the millilitre (measure unit)
        packagingUnitService.create(pid, measure("ml", bd("1"), bd("150"), bd("10")));

        // Receipt: 50 bottles × 100ml @ 10,000đ → 5,000ml into stock
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku100ml.id(), bd("50"), bd("10000"),
                "Nhập từ Cty TNHH Nông dược Việt Nông"));

        // Receipt 2: 20 bottles × 500ml @ 45,000đ → full quantity into stock (2% shrinkage recorded separately)
        PackagingUnitResponse pku500ml = packagingUnitService.findByProduct(pid).stream()
                .filter(u -> u.unitName().equals("Chai 500ml"))
                .findFirst().orElseThrow();
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku500ml.id(), bd("20"), bd("45000"),
                "Nhập bổ sung lô 500ml"));
    }

    private void seedThuocTruSau() {
        ProductResponse p = productService.create(new ProductRequest(
                "Thuốc trừ sâu Regent 800WG",
                "Thuốc BVTV",
                "Thuốc trừ sâu",
                BaseUnit.GRAM,
                SaleMode.WHOLE_UNIT,
                "Thuốc trừ sâu Regent 800WG dạng bột thấm nước, diệt sâu cuốn lá và sâu đục thân"
        ));
        Long pid = p.id();

        PackagingUnitResponse pku10g = packagingUnitService.create(pid, pkg("Gói 10g", bd("10"), bd("18000"), bd("20000"), true));
        packagingUnitService.create(pid, pkg("Gói 50g", bd("50"), bd("85000"), bd("95000"), false));
        packagingUnitService.create(pid, pkg("Hộp 200g", bd("200"), bd("320000"), bd("360000"), false));

        // Receipt: 100 packs × 10g @ 15,000đ → full quantity into stock (2% shrinkage recorded separately), WAC = 1,500đ/g
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku10g.id(), bd("100"), bd("15000"),
                "Nhập từ nhà phân phối Bảo vệ Thực vật An Giang"));
    }

    private void seedThuocDietCo() {
        ProductResponse p = productService.create(new ProductRequest(
                "Thuốc diệt cỏ Clincher 10EW",
                "Thuốc BVTV",
                "Thuốc diệt cỏ",
                BaseUnit.MILLILITER,
                SaleMode.WHOLE_UNIT,
                "Thuốc trừ cỏ hòa nước chọn lọc, hiệu quả trên cỏ lồng vực và cỏ chác trong ruộng lúa"
        ));
        Long pid = p.id();

        PackagingUnitResponse pku100ml = packagingUnitService.create(pid, pkg("Chai 100ml", bd("100"), bd("38000"), bd("43000"), true));
        PackagingUnitResponse pku500ml = packagingUnitService.create(pid, pkg("Chai 500ml", bd("500"), bd("180000"), bd("200000"), false));

        // Receipt: 30 bottles × 100ml @ 32,000đ → full quantity into stock (2% shrinkage recorded separately)
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku100ml.id(), bd("30"), bd("32000"),
                "Nhập từ Cty BVTV Miền Nam"));

        // Receipt 2: 10 bottles × 500ml @ 155,000đ → full quantity into stock (2% shrinkage recorded separately)
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku500ml.id(), bd("10"), bd("155000"),
                "Nhập bổ sung lô 500ml"));
    }

    // ── Case Study C: Seeds ──────────────────────────────────────────────────

    private void seedHatGiongDuaHau() {
        ProductResponse p = productService.create(new ProductRequest(
                "Hạt giống dưa hấu Hắc Mỹ Nhân F1",
                "Hạt giống",
                "Hạt giống rau quả",
                BaseUnit.PIECE,
                SaleMode.WHOLE_UNIT,
                "Giống dưa hấu không hạt, trái hình bầu dục, thịt đỏ tươi, ngọt thanh, năng suất cao"
        ));
        Long pid = p.id();

        PackagingUnitResponse pku10 = packagingUnitService.create(pid, pkg("Gói 10 hạt", bd("10"), bd("22000"), bd("25000"), true));
        packagingUnitService.create(pid, pkg("Hộp 50 hạt", bd("50"), bd("100000"), bd("115000"), false));

        // Receipt 1: 100 packs × 10 hạt @ 18,000đ → full quantity into stock (2% shrinkage recorded separately), WAC = 1,800đ/hạt
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku10.id(), bd("100"), bd("18000"),
                "Nhập từ Cty Hạt giống Đông Tây lô 1"));

        // Receipt 2: 20 packs × 10 hạt @ 19,000đ → full quantity into stock (2% shrinkage recorded separately), WAC → ~1,816đ/hạt
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku10.id(), bd("20"), bd("19000"),
                "Nhập từ Cty Hạt giống Đông Tây lô 2"));
    }

    private void seedHatGiongCaChua() {
        ProductResponse p = productService.create(new ProductRequest(
                "Hạt giống cà chua Cherry đỏ F1",
                "Hạt giống",
                "Hạt giống rau quả",
                BaseUnit.PIECE,
                SaleMode.WHOLE_UNIT,
                "Giống cà chua cherry trái nhỏ, màu đỏ bóng, ngọt giòn, thích hợp trồng chậu và nhà kính"
        ));
        Long pid = p.id();

        PackagingUnitResponse pku20 = packagingUnitService.create(pid, pkg("Gói 20 hạt", bd("20"), bd("15000"), bd("17000"), true));
        packagingUnitService.create(pid, pkg("Gói 100 hạt", bd("100"), bd("70000"), bd("80000"), false));

        // Receipt: 80 packs × 20 hạt @ 12,000đ → full quantity into stock (2% shrinkage recorded separately)
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku20.id(), bd("80"), bd("12000"),
                "Nhập từ Cty Giống Nông nghiệp Miền Nam"));
    }

    // ── Case Study D: Farm Tools ─────────────────────────────────────────────

    private void seedCuocBan() {
        ProductResponse p = productService.create(new ProductRequest(
                "Cuốc bàn cán gỗ bạch đàn",
                "Dụng cụ nông nghiệp",
                "Dụng cụ làm đất",
                BaseUnit.PIECE,
                SaleMode.WHOLE_UNIT,
                "Cuốc bàn lưỡi thép cứng, cán gỗ bạch đàn dài 120cm, dùng làm đất và làm cỏ"
        ));
        Long pid = p.id();

        PackagingUnitResponse pku1 = packagingUnitService.create(pid, pkg("1 cái", bd("1"), bd("75000"), bd("85000"), true));
        packagingUnitService.create(pid, pkg("Bộ 3 cái", bd("3"), bd("215000"), bd("240000"), false));

        // Receipt: 25 pieces @ 60,000đ → full quantity into stock (2% shrinkage recorded separately), WAC = 60,000đ/cái
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku1.id(), bd("25"), bd("60000"),
                "Nhập từ Cty TNHH Dụng cụ Nông nghiệp Hòa Phát"));
    }

    private void seedXengCan() {
        ProductResponse p = productService.create(new ProductRequest(
                "Xẻng lá mai cán nhôm",
                "Dụng cụ nông nghiệp",
                "Dụng cụ làm đất",
                BaseUnit.PIECE,
                SaleMode.WHOLE_UNIT,
                "Xẻng lá mai thép không gỉ, cán nhôm chống trơn, dùng đào đất và trộn phân"
        ));
        Long pid = p.id();

        PackagingUnitResponse pku1 = packagingUnitService.create(pid, pkg("1 cái", bd("1"), bd("95000"), bd("110000"), true));
        packagingUnitService.create(pid, pkg("Bộ 2 cái", bd("2"), bd("180000"), bd("210000"), false));

        // Receipt: 15 pieces @ 78,000đ → full quantity into stock (2% shrinkage recorded separately), WAC = 78,000đ/cái
        stockReceiptService.create(new StockReceiptRequest(
                pid, pku1.id(), bd("15"), bd("78000"),
                "Nhập từ nhà cung cấp Dụng cụ Miền Nam"));
    }

    // ── Sale Transactions ────────────────────────────────────────────────────

    private void seedSaleTransactions() {
        seedSale1WithReturn();
        seedSale2();
        seedSale3();
    }

    /**
     * Sale 1 — Khách lẻ mua lương thực và hạt giống, kèm 1 hàng trả lại.
     *
     * Line items:
     *   • Gạo ST25         — 2 túi 5kg  (retail)  → 2 × 90,000 = 180,000đ
     *   • Gạo nếp Bắc      — 1 túi 1kg  (retail)  → 1 × 25,000 =  25,000đ
     *   • Hạt giống dưa hấu — 3 gói 10 hạt (retail) → 3 × 25,000 = 75,000đ
     *
     * Return: 1 túi 5kg Gạo ST25 — Gạo bị ẩm, không đảm bảo chất lượng.
     */
    private void seedSale1WithReturn() {
        List<ProductResponse> allProducts = productService.search("", org.springframework.data.domain.Pageable.unpaged()).getContent();

        Long gaoST25Id    = findProductId(allProducts, "Gạo ST25");
        Long gaoNepBacId  = findProductId(allProducts, "Gạo nếp Bắc");
        Long duaHauId     = findProductId(allProducts, "Hạt giống dưa hấu Hắc Mỹ Nhân F1");

        Long pku5kgST25     = findDefaultUnitId(gaoST25Id);
        Long pku1kgNep      = findUnitByName(gaoNepBacId, "Túi 1kg");
        Long pku10DuaHau    = findDefaultUnitId(duaHauId);

        SaleTransactionResponse sale1 = saleService.create(new CreateSaleRequest(List.of(
                new SaleLineItemRequest(gaoST25Id,   pku5kgST25,  bd("2")),
                new SaleLineItemRequest(gaoNepBacId, pku1kgNep,   bd("1")),
                new SaleLineItemRequest(duaHauId,    pku10DuaHau, bd("3"))
        )));

        // Reload to get actual line item IDs
        SaleTransactionResponse sale1WithIds = saleService.findById(sale1.id());
        Long gaoST25LineItemId = sale1WithIds.lineItems().stream()
                .filter(li -> li.productId().equals(gaoST25Id))
                .map(SaleLineItemResponse::id)
                .findFirst().orElseThrow();

        // Return 1 bag of Gạo ST25
        returnService.create(new CreateReturnRequest(
                sale1.id(), gaoST25LineItemId, bd("1"),
                "Gạo bị ẩm, không đảm bảo chất lượng"));
    }

    /**
     * Sale 2 — Khách mua nông dược (thuốc và phân bón).
     *
     * Line items:
     *   • Thuốc trừ sâu Regent   — 5 gói 10g   (retail)  → 5 × 20,000 = 100,000đ
     *   • Thuốc diệt cỏ Clincher — 3 chai 100ml (retail)  → 3 × 43,000 = 129,000đ
     *   • Phân bón lá Yogen      — 10 chai 100ml (retail) → 10 × 14,000 = 140,000đ
     */
    private void seedSale2() {
        List<ProductResponse> allProducts = productService.search("", org.springframework.data.domain.Pageable.unpaged()).getContent();

        Long regentId   = findProductId(allProducts, "Thuốc trừ sâu Regent 800WG");
        Long clincherID = findProductId(allProducts, "Thuốc diệt cỏ Clincher 10EW");
        Long yogenId    = findProductId(allProducts, "Phân bón lá Yogen 25-5-5");

        Long pku10gRegent    = findDefaultUnitId(regentId);
        Long pku100mlClincher = findDefaultUnitId(clincherID);
        Long pku100mlYogen   = findDefaultUnitId(yogenId);

        saleService.create(new CreateSaleRequest(List.of(
                new SaleLineItemRequest(regentId,   pku10gRegent,     bd("5")),
                new SaleLineItemRequest(clincherID, pku100mlClincher, bd("3")),
                new SaleLineItemRequest(yogenId,    pku100mlYogen,    bd("10"))
        )));
    }

    /**
     * Sale 3 — Nhà nông mua gom để sản xuất (số lượng lớn).
     *
     * Line items:
     *   • Gạo lứt đỏ hữu cơ      — 3 túi 5kg (retail)   → 3 × 165,000 = 495,000đ
     *   • Hạt giống cà chua Cherry — 5 gói 20 hạt (retail) → 5 × 17,000 = 85,000đ
     *   • Cuốc bàn cán gỗ bạch đàn — 4 cái (retail)      → 4 × 85,000 = 340,000đ
     *   • Xẻng lá mai cán nhôm     — 2 cái (retail)      → 2 × 110,000 = 220,000đ
     */
    private void seedSale3() {
        List<ProductResponse> allProducts = productService.search("", org.springframework.data.domain.Pageable.unpaged()).getContent();

        Long gaoLutId   = findProductId(allProducts, "Gạo lứt đỏ hữu cơ");
        Long caChuaId   = findProductId(allProducts, "Hạt giống cà chua Cherry đỏ F1");
        Long cuocId     = findProductId(allProducts, "Cuốc bàn cán gỗ bạch đàn");
        Long xengId     = findProductId(allProducts, "Xẻng lá mai cán nhôm");

        Long pku5kgLut   = findUnitByName(gaoLutId, "Túi 5kg");
        Long pku20CaChua = findDefaultUnitId(caChuaId);
        Long pku1Cuoc    = findDefaultUnitId(cuocId);
        Long pku1Xeng    = findDefaultUnitId(xengId);

        saleService.create(new CreateSaleRequest(List.of(
                new SaleLineItemRequest(gaoLutId, pku5kgLut,   bd("3")),
                new SaleLineItemRequest(caChuaId, pku20CaChua, bd("5")),
                new SaleLineItemRequest(cuocId,   pku1Cuoc,    bd("4")),
                new SaleLineItemRequest(xengId,   pku1Xeng,    bd("2"))
        )));
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Long findProductId(List<ProductResponse> products, String name) {
        return products.stream()
                .filter(pr -> pr.name().equals(name))
                .map(ProductResponse::id)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Seed product not found: " + name));
    }

    private Long findDefaultUnitId(Long productId) {
        return packagingUnitService.findByProduct(productId).stream()
                .filter(PackagingUnitResponse::isDefault)
                .map(PackagingUnitResponse::id)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No default packaging unit for product: " + productId));
    }

    private Long findUnitByName(Long productId, String unitName) {
        return packagingUnitService.findByProduct(productId).stream()
                .filter(u -> u.unitName().equals(unitName))
                .map(PackagingUnitResponse::id)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Packaging unit '" + unitName + "' not found for product: " + productId));
    }

    // ── Owner's example: NPK fertilizer, 50 kg bag, sold whole or by the kg ──

    private void seedPhanBonNPK() {
        ProductResponse p = productService.create(new ProductRequest(
                "Phân bón NPK 16-16-8",
                "Phân bón",
                "Phân bón hạt",
                BaseUnit.GRAM,
                SaleMode.PARTIAL,
                "Phân NPK 16-16-8 bao 50kg, bán nguyên bao hoặc cân lẻ theo kg"
        ));
        Long pid = p.id();

        // Bao 50kg: whole 900,000 / bag; partial 1,000,000 per bag (= 20,000 per kg)
        PackagingUnitResponse bao50 = packagingUnitService.create(pid, new PackagingUnitRequest(
                "Bao 50kg", bd("50000"), true, bd("900000"), bd("1000000"), bd("0.1"), bd("0.1"), true));
        packagingUnitService.create(pid, measure("Kg", bd("1000"), bd("20000"), bd("0.1")));

        // Receipt: 10 bags @ 760,000đ → 500,000g into stock, 10,000g shrinkage recorded
        stockReceiptService.create(new StockReceiptRequest(
                pid, bao50.id(), bd("10"), bd("760000"),
                "Nhập từ Cty Phân bón Bình Điền"));
    }

    // ── Packaging unit helpers ───────────────────────────────────────────────

    /** Sealed package unit of a whole-unit product. */
    private static PackagingUnitRequest pkg(String name, BigDecimal factor, BigDecimal wholePrice,
                                            BigDecimal partialPrice, boolean isDefault) {
        return new PackagingUnitRequest(name, factor, true, wholePrice, partialPrice, null, null, isDefault);
    }

    /** Sealed package unit of a PARTIAL product: may also be sold in steps of 0.1 package. */
    private static PackagingUnitRequest partialPkg(String name, BigDecimal factor, BigDecimal wholePrice,
                                                   BigDecimal partialPrice, boolean isDefault) {
        return new PackagingUnitRequest(name, factor, true, wholePrice, partialPrice,
                bd("0.1"), bd("0.1"), isDefault);
    }

    /** Measure unit (Kg, ml…): never sealed, partial price only. */
    private static PackagingUnitRequest measure(String name, BigDecimal factor, BigDecimal partialPrice,
                                                BigDecimal step) {
        return new PackagingUnitRequest(name, factor, false, null, partialPrice, step, step, false);
    }

    private static BigDecimal bd(String val) {
        return new BigDecimal(val);
    }
}
