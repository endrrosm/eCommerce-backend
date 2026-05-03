UPDATE orders
SET
    status = UPPER(TRIM(status)),
    payment_status = UPPER(TRIM(payment_status)),
    payment_method = UPPER(TRIM(payment_method));

UPDATE orders
SET payment_method = 'CARD'
WHERE payment_method = 'CREDIT_CARD';

UPDATE reviews
SET sentiment = UPPER(TRIM(sentiment));

UPDATE users
SET role_type = UPPER(TRIM(role_type));

ALTER TABLE orders
    MODIFY status ENUM('PENDING', 'PROCESSING', 'SHIPPED', 'DELIVERED', 'CANCELLED') NULL,
    MODIFY payment_status ENUM('PENDING', 'PAID', 'AUTHORIZED', 'FAILED', 'CAPTURED', 'REFUNDED', 'VOIDED') NULL,
    MODIFY payment_method ENUM('STRIPE', 'CARD', 'BANK_TRANSFER', 'CASH_ON_DELIVERY', 'WALLET') NULL;

ALTER TABLE reviews
    MODIFY sentiment ENUM('POSITIVE', 'NEGATIVE', 'NEUTRAL') NULL;

ALTER TABLE users
    MODIFY role_type ENUM('ADMIN', 'INDIVIDUAL', 'SELLER', 'CORPORATE', 'CORPORATE_USER', 'BUSINESS', 'B2B') NULL;
