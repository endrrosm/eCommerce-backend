-- Move store ownership from orders to order_items.
-- Run this against the existing MySQL database before starting the backend
-- with the updated entities.

SET @db_name = DATABASE();

SET @has_order_items_store_id = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = @db_name
      AND TABLE_NAME = 'order_items'
      AND COLUMN_NAME = 'store_id'
);

SET @add_order_items_store_id_sql = IF(
    @has_order_items_store_id = 0,
    'ALTER TABLE order_items ADD COLUMN store_id BIGINT NULL AFTER product_image_url',
    'SELECT 1'
);
PREPARE add_order_items_store_id_stmt FROM @add_order_items_store_id_sql;
EXECUTE add_order_items_store_id_stmt;
DEALLOCATE PREPARE add_order_items_store_id_stmt;

UPDATE order_items oi
LEFT JOIN products p ON p.id = oi.product_id
LEFT JOIN orders o ON o.id = oi.order_id
SET oi.store_id = COALESCE(oi.store_id, p.store_id, o.store_id)
WHERE oi.store_id IS NULL;

ALTER TABLE order_items
    MODIFY COLUMN store_id BIGINT NOT NULL;

SET @has_order_items_store_index = (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = @db_name
      AND TABLE_NAME = 'order_items'
      AND INDEX_NAME = 'idx_order_items_store_id'
);

SET @create_order_items_store_index_sql = IF(
    @has_order_items_store_index = 0,
    'CREATE INDEX idx_order_items_store_id ON order_items (store_id)',
    'SELECT 1'
);
PREPARE create_order_items_store_index_stmt FROM @create_order_items_store_index_sql;
EXECUTE create_order_items_store_index_stmt;
DEALLOCATE PREPARE create_order_items_store_index_stmt;

SET @has_orders_store_id = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = @db_name
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'store_id'
);

SET @drop_orders_store_id_sql = IF(
    @has_orders_store_id = 1,
    'ALTER TABLE orders DROP COLUMN store_id',
    'SELECT 1'
);
PREPARE drop_orders_store_id_stmt FROM @drop_orders_store_id_sql;
EXECUTE drop_orders_store_id_stmt;
DEALLOCATE PREPARE drop_orders_store_id_stmt;
