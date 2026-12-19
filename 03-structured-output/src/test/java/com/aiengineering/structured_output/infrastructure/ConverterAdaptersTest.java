package com.aiengineering.structured_output.infrastructure;

import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.infrastructure.springai.BeanJsonCodec;
import com.aiengineering.structured_output.infrastructure.springai.BeanSchemaProvider;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The adapters against Spring AI's REAL converter: this is what would happen to a model's reply. No key, no network. */
class ConverterAdaptersTest {
    private final BeanJsonCodec codec = new BeanJsonCodec();
    private final BeanSchemaProvider schemas = new BeanSchemaProvider();

    @Test
    void theSchemaListsEveryFieldOfTheRecord() {
        String s = schemas.jsonSchema(InvoiceData.class);
        assertThat(s).contains("\"vendor\"", "\"invoiceNumber\"", "\"total\"", "\"currency\"", "\"lineItems\"").contains("\"type\"");
    }

    @Test
    void anEnumInTheSchemaListsItsAllowedValues() {
        String s = schemas.jsonSchema(Triage.class);
        assertThat(s).contains("BILLING", "TECHNICAL", "ACCOUNT", "OTHER", "LOW", "MEDIUM", "HIGH");
    }

    @Test
    void validJsonBecomesATypedRecordWithBigDecimalMoney() {
        var inv = codec.read("{\"vendor\":\"ACME\",\"invoiceNumber\":\"INV-1\",\"total\":50.10,\"currency\":\"USD\",\"lineItems\":[\"a\",\"b\"]}", InvoiceData.class);
        assertThat(inv.vendor()).isEqualTo("ACME");
        assertThat(inv.total()).isEqualByComparingTo(new BigDecimal("50.10"));
        assertThat(inv.lineItems()).containsExactly("a", "b");
    }

    @Test
    void missingAndNullFieldsBecomeNullNotAnError() {
        var inv = codec.read("{\"vendor\":\"ACME\",\"total\":null}", InvoiceData.class);
        assertThat(inv.vendor()).isEqualTo("ACME");
        assertThat(inv.total()).isNull();
        assertThat(inv.currency()).isNull();
    }

    @Test
    void anEnumValueIsParsedAndAnUnknownOneIsRejected() {
        var t = codec.read("{\"category\":\"BILLING\",\"priority\":\"HIGH\",\"summary\":\"x\"}", Triage.class);
        assertThat(t.category().name()).isEqualTo("BILLING");
        assertThatThrownBy(() -> codec.read("{\"category\":\"REFUND\",\"priority\":\"HIGH\",\"summary\":\"x\"}", Triage.class))
                .isInstanceOf(UnparseableOutput.class);
    }

    @Test
    void notJsonAndWrongTypesAreUnparseableWithAShortReason() {
        for (String bad : new String[]{"Sure! Here is the invoice:", "{\"vendor\":", "{\"total\":\"fifty\"}", "[1,2,3]", ""}) {
            assertThatThrownBy(() -> codec.read(bad, InvoiceData.class)).as(bad).isInstanceOf(UnparseableOutput.class)
                    .satisfies(e -> {
                        assertThat(e.getMessage()).isNotBlank();
                        assertThat(e.getMessage().length()).isLessThanOrEqualTo(203);
                        assertThat(e.getMessage()).doesNotContain("\n");
                    });
        }
    }

    @Test
    void aSingleElementTypeParsesToo() {
        var a = codec.read("{\"owner\":null,\"task\":\"Book a room\",\"due\":\"Fri\"}", ActionItem.class);
        assertThat(a.owner()).isNull();
        assertThat(a.task()).isEqualTo("Book a room");
    }
}
