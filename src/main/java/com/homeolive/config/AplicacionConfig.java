package com.homeolive.config;

import com.homeolive.modelo.Zona;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;

@Configuration
@EnableScheduling
public class AplicacionConfig {

    @Bean
    public Clock reloj() {
        return Clock.system(Zona.LIMA);
    }

    /**
     * Coste de BCrypt para los hashes nuevos. Las contraseñas guardadas con otro coste se vuelven a cifrar
     * con este en el siguiente inicio de sesión correcto (ver AutenticacionModelo).
     */
    public static final int COSTE_BCRYPT = 10;

    @Bean
    public PasswordEncoder codificadorClaves() {
        return new BCryptPasswordEncoder(COSTE_BCRYPT);
    }
}
