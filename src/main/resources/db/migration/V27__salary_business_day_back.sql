ALTER TABLE salary_profiles ADD COLUMN first_day_type VARCHAR(8);
ALTER TABLE salary_profiles ADD COLUMN second_day_type VARCHAR(8);
UPDATE salary_profiles SET first_day_type = 'FIXED' WHERE first_day IS NOT NULL;
UPDATE salary_profiles SET second_day_type = 'FIXED' WHERE second_day IS NOT NULL;
