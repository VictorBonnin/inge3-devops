package com.example.insurance;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

/** Reads the shared contracts from the repository root (see build.gradle). */
public final class ContractSchemas {

    private ContractSchemas() {
    }

    public static Path contracts() {
        return Path.of(System.getProperty("contracts.dir", "../../contracts"));
    }

    public static Set<ValidationMessage> validate(String relativeSchema, JsonNode document) throws IOException {
        JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        try (InputStream schema = Files.newInputStream(contracts().resolve(relativeSchema))) {
            JsonSchema jsonSchema = factory.getSchema(schema);
            return jsonSchema.validate(document);
        }
    }
}
