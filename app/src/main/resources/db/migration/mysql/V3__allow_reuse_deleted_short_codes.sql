ALTER TABLE short_links
    DROP INDEX uk_short_links_code;

ALTER TABLE short_links
    ADD COLUMN active_code VARCHAR(7)
        GENERATED ALWAYS AS (
            CASE
                WHEN status = 'ACTIVE' THEN code
                ELSE NULL
            END
        ) VIRTUAL;

CREATE UNIQUE INDEX uk_short_links_active_code
    ON short_links (active_code);