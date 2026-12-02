-- ============================================================================
--  Khách đặt SÁT ngưỡng — để thử đường gửi TỰ ĐỘNG (không bấm nút nào)
--
--  Chạy (chạy lại nhiều lần được):
--    docker exec -i argostore-mysql-1 mysql -uagrostore -pagrostore agrostore \
--      < backend/sample-data/debt-alert-edge.sql
--
--  Khác gì debt-alert-demo.sql: file kia đặt khách ĐÃ vượt ngưỡng, dùng để thử
--  nút "Rà soát tất cả khách". File này đặt khách CÒN THIẾU 200.000đ là vượt, nên
--  một đơn bán nợ nhỏ sẽ tự kích hoạt cảnh báo qua đúng đường chạy thật:
--
--    bán nợ -> commit -> DebtBalanceChangedEvent -> AFTER_COMMIT -> Telegram
--
--  QUAN TRỌNG: ĐỪNG bấm "Rà soát tất cả khách" trước khi bán. Rà soát sẽ chốt
--  (latch) những rule mà khách đã vượt, và cảnh báo chỉ bắn một lần cho mỗi lần
--  vượt — bấm trước thì lúc bán sẽ không thấy gì và tưởng là lỗi.
--
--  Tiền tố '0990001%' khớp 0990001001..1003 và KHÔNG khớp 0990000001..0006 của
--  file demo kia, nên hai file dọn dữ liệu riêng của mình, không đè nhau.
-- ============================================================================

-- ── Dọn dữ liệu của lần chạy trước (đúng thứ tự khoá ngoại) ────────────────
DELETE s FROM debt_alert_states s
  JOIN customers c ON c.id = s.customer_id WHERE c.phone LIKE '0990001%';
DELETE l FROM customer_debt_ledger l
  JOIN customers c ON c.id = l.customer_id WHERE c.phone LIKE '0990001%';
DELETE d FROM customer_debts d
  JOIN customers c ON c.id = d.customer_id WHERE c.phone LIKE '0990001%';
DELETE FROM customers WHERE phone LIKE '0990001%';

-- ── Bật 2 cảnh báo và đặt mức chung 20 triệu ───────────────────────────────
UPDATE debt_alert_rules SET enabled = TRUE
 WHERE name IN ('Chạm hạn mức nợ', 'Sắp chạm hạn mức (80%)');
UPDATE debt_alert_rules SET enabled = TRUE, threshold_amount = 20000000.00
 WHERE name = 'Nợ trên 20 triệu';

-- ── Ba khách, mỗi người thiếu đúng 200.000đ là vượt một ngưỡng khác nhau ───
--
--  Khách            Hạn mức   Dư nợ        Ngưỡng sắp vượt   Bán nợ 200k thì…
--  Sát80             10tr      7.800.000    8.000.000 (80%)   báo "Sắp chạm hạn mức (80%)"
--  SátTrần           10tr      9.800.000   10.000.000 (100%)  báo "Chạm hạn mức nợ"
--  SátChung         (không)   19.800.000   20.000.000 chung   báo "Nợ trên 20 triệu"
--
--  SátTrần đang ở 9,8tr nên đã quá mốc 80% (8tr) từ trước. Đơn bán nợ vì vậy chỉ
--  bắn thêm rule 100% — đúng thiết kế: không bắn lại rule đã chốt.
INSERT INTO customers
  (full_name, phone, home_address, credit_limit, debt_interest_rate,
   debt_interest_grace_days, notes, is_active,
   debt_principal, debt_interest, debt_prepaid, overdue_since)
VALUES
  ('Đặng Văn Sát80',   '0990001001', 'Thôn 7, Cư Kuin', 10000000.00, 1.50, 30,
   'DEMO tự động — thiếu 200k là vượt 80% hạn mức', TRUE,
    7800000.00, 0.00, 0.00, NULL),

  ('Bùi Thị SátTrần',  '0990001002', 'Thôn 8, Cư Kuin', 10000000.00, 1.50, 30,
   'DEMO tự động — thiếu 200k là chạm trần hạn mức', TRUE,
    9800000.00, 0.00, 0.00, NULL),

  ('Ngô Văn SátChung', '0990001003', 'Thôn 9, Cư Kuin',       0.00, 1.50, 30,
   'DEMO tự động — không hạn mức riêng, thiếu 200k là vượt mức chung 20tr', TRUE,
   19800000.00, 0.00, 0.00, NULL);

-- ── Khoản nợ tương ứng, chưa tới hạn để không lẫn vào mục "Quá hạn" ───────
INSERT INTO customer_debts
  (customer_id, origin_type, principal_amount, principal_remaining,
   interest_accrued, interest_remaining, opened_on, due_date, grace_days_granted, status)
SELECT c.id, 'OPENING_BALANCE', v.principal, v.principal, 0.00, 0.00,
       DATE_SUB(CURDATE(), INTERVAL 5 DAY),
       DATE_ADD(CURDATE(), INTERVAL 25 DAY), 30, 'OPEN'
  FROM customers c
  JOIN (      SELECT '0990001001' AS phone,  7800000.00 AS principal
        UNION SELECT '0990001002',           9800000.00
        UNION SELECT '0990001003',          19800000.00
       ) v ON v.phone = c.phone;

INSERT INTO customer_debt_ledger
  (customer_id, debt_id, entry_type, amount, balance_after,
   principal_delta, interest_delta, prepaid_delta, occurred_at, note, created_by)
SELECT d.customer_id, d.id, 'OPENING_BALANCE',
       d.principal_remaining, d.principal_remaining,
       d.principal_remaining, 0.00, 0.00,
       TIMESTAMP(d.opened_on), 'Nợ đầu kỳ (dữ liệu demo)', 'demo-seed'
  FROM customer_debts d
  JOIN customers c ON c.id = d.customer_id
 WHERE c.phone LIKE '0990001%';

-- ── Kiểm tra: còn thiếu bao nhiêu là vượt ──────────────────────────────────
-- Ngưỡng sắp vượt = mốc gần nhất còn Ở TRÊN dư nợ hiện tại, nên SátTrần hiện 10tr
-- (đã qua mốc 8tr) chứ không phải 8tr.
SELECT c.full_name                                     AS khach,
       c.phone                                         AS sdt,
       c.credit_limit                                  AS han_muc,
       c.debt_principal + c.debt_interest              AS du_no,
       CASE
         WHEN c.credit_limit <= 0 THEN 20000000.00
         WHEN c.debt_principal + c.debt_interest < c.credit_limit * 0.80
              THEN c.credit_limit * 0.80
         ELSE c.credit_limit
       END                                             AS nguong_sap_vuot,
       (CASE
          WHEN c.credit_limit <= 0 THEN 20000000.00
          WHEN c.debt_principal + c.debt_interest < c.credit_limit * 0.80
               THEN c.credit_limit * 0.80
          ELSE c.credit_limit
        END) - (c.debt_principal + c.debt_interest)    AS con_thieu_de_vuot,
       (SELECT COUNT(*) FROM customer_debt_ledger l WHERE l.customer_id = c.id)
                                                       AS so_dong_so_cai,
       (SELECT COUNT(*) FROM debt_alert_states s WHERE s.customer_id = c.id)
                                                       AS latch_dang_giu
  FROM customers c
 WHERE c.phone LIKE '0990001%'
 ORDER BY du_no;
