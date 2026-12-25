CREATE TABLE shipments (
    id         uuid PRIMARY KEY,
    product    text NOT NULL,
    country    text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
