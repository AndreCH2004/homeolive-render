package com.homeolive.cuenta;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Component
class CodigosCuenta {

    private final SecureRandom azar = new SecureRandom();
    private final SecretKeySpec clave;

    CodigosCuenta(@Qualifier("claveHmac") byte[] clave) {
        this.clave = new SecretKeySpec(clave, "HmacSHA256");
    }

    String codigo() {
        return formatear(azar.nextInt(1_000_000));
    }

    static String formatear(int numero) {
        return String.format(Locale.ROOT, "%06d", numero);
    }

    String token() {
        byte[] bytes = new byte[32];
        azar.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    String hmac(String dominio, String... campos) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(clave);
            agregar(mac, dominio);
            for (String campo : campos) {
                agregar(mac, campo);
            }
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC no disponible.", e);
        }
    }

    private void agregar(Mac mac, String campo) {
        byte[] bytes = campo.getBytes(StandardCharsets.UTF_8);
        mac.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        mac.update(bytes);
    }

    String hashToken(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 no disponible.", e);
        }
    }

    boolean coincide(String esperado, String calculado) {
        return MessageDigest.isEqual(esperado.getBytes(StandardCharsets.US_ASCII),
                calculado.getBytes(StandardCharsets.US_ASCII));
    }
}
