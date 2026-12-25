CREATE TABLE orders (
    id         uuid PRIMARY KEY,
    product    text NOT NULL,
    quantity   integer NOT NULL CHECK (quantity > 0),
    created_at timestamptz NOT NULL DEFAULT now()
);
