package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.SchemaInfo;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.port.SchemaProvider;
import org.springframework.stereotype.Service;

import java.util.List;

/** Shows the JSON schema of each target type, for free. WHY: the schema is part of EVERY prompt, so it is input tokens you pay on every call. */
@Service
public class SchemaService {
    private final SchemaProvider schemas;

    public SchemaService(SchemaProvider schemas) {
        this.schemas = schemas;
    }

    public List<SchemaInfo> all() {
        return List.of(
                info("InvoiceData", "record with strings, a BigDecimal and a list", InvoiceData.class),
                info("Triage", "two enums and a string", Triage.class),
                info("ActionItem", "one element of a list result", ActionItem.class));
    }

    private SchemaInfo info(String name, String description, Class<?> type) {
        String schema = schemas.jsonSchema(type);
        return new SchemaInfo(name, description, schema, Math.max(1, schema.length() / 4), schemas.nativeSchema(type));
    }
}
