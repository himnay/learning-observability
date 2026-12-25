CREATE TABLE payments (
    id         uuid PRIMARY KEY,
    amount     numeric NOT NULL,
    result     text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
