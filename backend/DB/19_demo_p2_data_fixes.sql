USE esun_shop;
SET NAMES utf8mb4;

-- Task 101: data written by code that has since been fixed.
-- 1) The payment FAQ promised cash on delivery, which does not exist. Only the untouched seed answer is replaced.
-- 2) Product names used to be stored HTML-escaped, so buyers saw "&lt;". Undo exactly the four replacements it made.
--    Known limit: "&" was never escaped, so a name whose seller really typed "&lt;" cannot be told apart and becomes "<".
--    Nothing depends on the name (it is display text), and the seller can edit it back.
-- Flyway/prod equivalent: db/migration/V5__demo_p2_data_fixes.sql. On a fresh database this changes nothing.
-- An existing dev database needs it once, by hand.
UPDATE faq
SET answer = '目前支援信用卡線上付款，訂單成立後請至「我的訂單」完成付款；暫不支援貨到付款。'
WHERE question = '目前提供哪些付款方式？'
  AND answer = '目前支援信用卡付款與貨到付款兩種方式，結帳時可自由選擇。';

UPDATE product
SET product_name = REPLACE(REPLACE(REPLACE(REPLACE(product_name,
        '&lt;', '<'), '&gt;', '>'), '&quot;', '"'), '&#39;', '\'')
WHERE product_name LIKE '%&lt;%' OR product_name LIKE '%&gt;%'
   OR product_name LIKE '%&quot;%' OR product_name LIKE '%&#39;%';
