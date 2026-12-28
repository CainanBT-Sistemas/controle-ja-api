package com.cainanbt.softwares.controleja.utils;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

import java.math.BigDecimal;

/**
 * Aceita apenas numeros JSON reais para evitar ambiguidade de mascara/localidade.
 */
public class StrictBigDecimalDeserializer extends ValueDeserializer<BigDecimal> {

    @Override
    public BigDecimal deserialize(JsonParser parser, DeserializationContext context) {
        JsonToken token = parser.currentToken();
        if (token == JsonToken.VALUE_NUMBER_INT || token == JsonToken.VALUE_NUMBER_FLOAT) {
            return parser.getDecimalValue();
        }
        return (BigDecimal) context.handleUnexpectedToken(
                context.constructType(BigDecimal.class),
                token,
                parser,
                "Informe um numero JSON sem aspas, sem separador de milhar e usando ponto como decimal."
        );
    }
}
