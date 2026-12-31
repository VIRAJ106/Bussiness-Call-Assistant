CREATE FUNCTION enforce_stock_tenant() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM items WHERE tenant_id = NEW.tenant_id AND id = NEW.item_id)
       OR NOT EXISTS (SELECT 1 FROM locations WHERE tenant_id = NEW.tenant_id AND id = NEW.location_id) THEN
        RAISE EXCEPTION 'Invalid item or location' USING ERRCODE = 'IS010';
    END IF;
    RETURN NEW;
END $$;

-- BEFORE INSERT also runs on the attempted insertion of an INSERT ... ON CONFLICT.
CREATE TRIGGER verify_level_tenant BEFORE INSERT OR UPDATE OF tenant_id, item_id, location_id ON stock_levels
FOR EACH ROW EXECUTE FUNCTION enforce_stock_tenant();
