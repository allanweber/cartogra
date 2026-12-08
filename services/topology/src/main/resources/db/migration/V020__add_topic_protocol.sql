ALTER TABLE dependencies DROP CONSTRAINT dependencies_protocol_check;
ALTER TABLE dependencies ADD CONSTRAINT dependencies_protocol_check
    CHECK (protocol IN ('http', 'grpc', 'kafka', 'db', 'topic'));
