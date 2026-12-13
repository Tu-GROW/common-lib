package com.iris.common.lib.pii.config;

import com.iris.common.lib.pii.crypto.CryptoService;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;


/** Use on entity fields: @Convert(converter = PiiConverter.class). Reads are purpose-guarded. */
@Converter
public class PiiConverter implements AttributeConverter<String, byte[]> {

    private final CryptoService crypto;

    public PiiConverter(CryptoService crypto) { this.crypto = crypto; }

    @Override public byte[] convertToDatabaseColumn(String v) { return v == null ? null : crypto.encrypt(v); }
    @Override public String convertToEntityAttribute(byte[] v) { return v == null ? null : crypto.decrypt(v); }
}
