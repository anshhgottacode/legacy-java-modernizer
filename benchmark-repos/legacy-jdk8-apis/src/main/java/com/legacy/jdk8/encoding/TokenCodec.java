package com.legacy.jdk8.encoding;

import org.springframework.stereotype.Component;
import sun.misc.BASE64Decoder;
import sun.misc.BASE64Encoder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
public class TokenCodec {

    public String encode(String plainText) {
        if (plainText == null) {
            throw new IllegalArgumentException("plainText must not be null");
        }
        BASE64Encoder encoder = new BASE64Encoder();
        String encoded = encoder.encode(plainText.getBytes(StandardCharsets.UTF_8));
        return encoded.replace("\r", "").replace("\n", "");
    }

    public String decode(String encoded) {
        if (encoded == null || encoded.trim().isEmpty()) {
            throw new IllegalArgumentException("encoded token must not be blank");
        }
        try {
            BASE64Decoder decoder = new BASE64Decoder();
            byte[] decoded = decoder.decodeBuffer(encoded);
            return new String(decoded, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Failed to decode Base64 token", ex);
        }
    }
}
