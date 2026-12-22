DROP TABLE gas_station_rankings;

ALTER TABLE transactions
    DROP CONSTRAINT fk_transactions_gas_station,
    DROP COLUMN gas_station_id;

DROP TABLE gas_stations;
