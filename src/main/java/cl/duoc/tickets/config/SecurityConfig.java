package cl.duoc.tickets.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Seguridad del microservicio: todas las rutas /api/** exigen un JWT válido emitido por Azure AD B2C.
 *
 * - Firma: se verifica con las llaves públicas del tenant (jwks_uri).
 * - Issuer: el token debe venir de nuestro tenant sumativa2.
 * - Audience: el token debe estar emitido para la app "front-tickets".
 * - Rol: se lee del claim personalizado extension_consultaRole.
 *     admin    -> puede hacer todo (generar, subir, modificar, eliminar, consultar).
 *     consulta -> solo puede consultar (GET: descargar, historial, estadísticas).
 *
 * Respuestas: sin token o token inválido = 401 Unauthorized; token válido sin el rol necesario = 403 Forbidden.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String ROL_ADMIN = "ADMIN";
    public static final String ROL_CONSULTA = "CONSULTA";

    @Value("${app.security.jwk-set-uri}")
    private String jwkSetUri;

    @Value("${app.security.issuer}")
    private String issuer;

    @Value("${app.security.audience}")
    private String audience;

    @Value("${app.security.role-claim}")
    private String roleClaim;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // API REST sin sesiones ni formularios: cada petición trae su propio token
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Públicos: estado del servicio (lo usa el pipeline para verificar el despliegue)
                        .requestMatchers("/", "/actuator/health", "/actuator/info", "/error").permitAll()
                        // Consultas: rol consulta o admin
                        .requestMatchers(HttpMethod.GET, "/api/**").hasAnyRole(ROL_CONSULTA, ROL_ADMIN)
                        // Generar, subir a S3, modificar y eliminar: solo admin
                        .requestMatchers(HttpMethod.POST, "/api/**").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.PUT, "/api/**").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.DELETE, "/api/**").hasRole(ROL_ADMIN)
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt
                                .decoder(jwtDecoder())
                                .jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint((req, res, e) ->
                                escribirError(res, HttpStatus.UNAUTHORIZED, "Token JWT ausente o inválido: " + e.getMessage()))
                        .accessDeniedHandler((req, res, e) ->
                                escribirError(res, HttpStatus.FORBIDDEN, "Tu rol no tiene permiso para esta operación")));
        return http.build();
    }

    /** Valida firma (jwks_uri), vigencia, issuer y audience del token. */
    @Bean
    public JwtDecoder jwtDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience() != null && jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "El token no fue emitido para esta aplicación (aud)", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer), audienceValidator));
        return decoder;
    }

    /** Convierte el claim extension_consultaRole ("admin" / "consulta") en ROLE_ADMIN / ROLE_CONSULTA. */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(this::rolesDesdeClaim);
        // Identificador del usuario autenticado = claim "sub" (id único del usuario en B2C)
        converter.setPrincipalClaimName("sub");
        return converter;
    }

    private Collection<GrantedAuthority> rolesDesdeClaim(Jwt jwt) {
        String rol = jwt.getClaimAsString(roleClaim);
        if (rol == null || rol.isBlank()) {
            return List.of();
        }
        return List.of(new SimpleGrantedAuthority("ROLE_" + rol.trim().toUpperCase(Locale.ROOT)));
    }

    private void escribirError(HttpServletResponse res, HttpStatus status, String mensaje) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("mensaje", mensaje);
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(res.getOutputStream(), body);
    }
}
