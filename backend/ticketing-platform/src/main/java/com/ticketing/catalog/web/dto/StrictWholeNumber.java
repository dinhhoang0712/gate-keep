package com.ticketing.catalog.web.dto;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;

/**
 * Accepts only a JSON integer token that fits the target type: no fractional number is truncated, no quoted number is
 * coerced, no overflow wraps. Anything else fails binding (HTTP 400). Used by monetary and quantity fields where silent
 * rounding would change what the organizer asked for.
 */
final class StrictWholeNumber {

    private StrictWholeNumber() {
    }

    static final class LongValue extends StdDeserializer<Long> {
        LongValue() {
            super(Long.class);
        }

        @Override
        public Long deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return (Long) ctxt.handleUnexpectedToken(Long.class, p);
            }
            try {
                return p.getLongValue(); // throws on overflow
            } catch (com.fasterxml.jackson.core.exc.InputCoercionException e) {
                return (Long) ctxt.handleUnexpectedToken(Long.class, p);
            }
        }
    }

    static final class IntValue extends StdDeserializer<Integer> {
        IntValue() {
            super(Integer.class);
        }

        @Override
        public Integer deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return (Integer) ctxt.handleUnexpectedToken(Integer.class, p);
            }
            try {
                return p.getIntValue();
            } catch (com.fasterxml.jackson.core.exc.InputCoercionException e) {
                return (Integer) ctxt.handleUnexpectedToken(Integer.class, p);
            }
        }
    }
}
