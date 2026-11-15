CREATE TABLE product (
    slug        VARCHAR(100)  PRIMARY KEY,
    name        VARCHAR(200)  NOT NULL,
    description VARCHAR(500),
    price       NUMERIC(10,2) NOT NULL CHECK (price > 0),
    currency    VARCHAR(3)    NOT NULL
);
