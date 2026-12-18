package consulting.segieth.base.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * VFS nur aus dem Heimnetz ({@link HomeNetwork}): von draußen, etwa über
 * computer.segieth.cologne, gibt es „Kein Zugriff“ – für jede Anfrage, also auch für die
 * Anmeldung, Bilder und Videos. Läuft vor allem anderen, auch vor Spring Security.
 * Abschalten mit {@code vfs.zugriff.nur-heimnetz=false}, weitere interne Namen in
 * {@code vfs.zugriff.hosts}.
 */
@Configuration
public class HomeNetworkFilter {

    private static final Logger log = LoggerFactory.getLogger(HomeNetworkFilter.class);

    static final String DENIED = """
            <!DOCTYPE html><html lang="de"><head><meta charset="utf-8"><title>VFS</title></head>
            <body style="font-family:sans-serif;margin:3em"><h1>🗂 VFS</h1>
            <p>Kein Zugriff: VFS ist nur im Heimnetz erreichbar.</p></body></html>
            """;

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> homeNetworkOnly(
            @Value("${vfs.zugriff.nur-heimnetz:true}") boolean enabled,
            @Value("${vfs.zugriff.hosts:}") String hosts) {
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(
                filter(new HomeNetwork(Arrays.asList(hosts.split(",")))));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setEnabled(enabled);
        registration.setName("vfsHomeNetworkOnly");
        return registration;
    }

    static OncePerRequestFilter filter(HomeNetwork homeNetwork) {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                if (homeNetwork.contains(request)) {
                    chain.doFilter(request, response);
                    return;
                }
                log.info("Kein Zugriff von außerhalb des Heimnetzes: {} über {} auf {}", request.getRemoteAddr(),
                        request.getHeader("Host"), request.getRequestURI());
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType("text/html;charset=UTF-8");
                response.getOutputStream().write(DENIED.getBytes(StandardCharsets.UTF_8));
            }
        };
    }
}
