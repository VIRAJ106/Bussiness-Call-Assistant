CREATE FUNCTION validate_transition() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.state <> OLD.state AND NOT (
        (OLD.state = 'created' AND NEW.state = 'pending_approval') OR
        (OLD.state = 'pending_approval' AND NEW.state IN ('approved', 'rejected')) OR
        (OLD.state = 'approved' AND NEW.state IN ('committed', 'failed'))
    ) THEN
        RAISE EXCEPTION 'Invalid transition from % to %', OLD.state, NEW.state;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER valid_state_change BEFORE UPDATE OF state ON commitments
    FOR EACH ROW EXECUTE FUNCTION validate_transition();
