package consulting.segieth.base.security;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Kommt eine Anfrage aus dem Heimnetz? Dafür muss beides stimmen:
 * <ul>
 * <li>die Adresse im Browser ist intern: eine interne IP-Adresse, {@code localhost}, ein Name
 * ohne Punkt, einer unter {@code .fritz.box}, {@code .local}, {@code .lan}, {@code .home.arpa},
 * {@code .internal} oder einer aus {@code vfs.zugriff.hosts};</li>
 * <li>die Verbindung kommt aus dem Heimnetz: die echte Gegenstelle (nicht, was ein Absender in
 * {@code X-Forwarded-For} behauptet) und, über einen Proxy, auch jeder weitergereichte Absender
 * hat eine interne Adresse.</li>
 * </ul>
 * Den Namen im Browser kann jeder Absender selbst setzen, die Gegenstelle nicht; ein Proxy im
 * Heimnetz hängt die echte Adresse von draußen an {@code X-Forwarded-For} an.
 */
public final class HomeNetwork {

    private static final Pattern FORWARDED_PART = Pattern.compile("(?i)(for|host)=\"?([^;,\"]+)\"?");
    private static final List<String> INTERNAL_SUFFIXES = List.of(".fritz.box", ".local", ".lan", ".home.arpa", ".internal");

    private final Set<String> extraHosts;

    public HomeNetwork(Collection<String> extraHosts) {
        this.extraHosts = extraHosts.stream().map(String::strip).filter(h -> !h.isEmpty())
                .map(h -> h.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    /** Aus dem Heimnetz und über eine interne Adresse aufgerufen? */
    public boolean contains(HttpServletRequest request) {
        HttpServletRequest raw = unwrap(request);
        // echte Gegenstelle: vor Springs ForwardedHeaderFilter
        if (!internalAddress(raw.getRemoteAddr())) return false;

        List<String> hosts = new ArrayList<>();
        hosts.add(raw.getHeader("Host") != null ? raw.getHeader("Host") : raw.getServerName());
        List<String> senders = new ArrayList<>();
        for (String value : headers(raw, "X-Forwarded-Host")) hosts.addAll(split(value));
        for (String value : headers(raw, "X-Forwarded-For")) senders.addAll(split(value));
        for (String value : headers(raw, "X-Real-IP")) senders.addAll(split(value));
        for (String value : headers(raw, "Forwarded")) {
            Matcher m = FORWARDED_PART.matcher(value);
            while (m.find()) {
                (m.group(1).equalsIgnoreCase("for") ? senders : hosts).add(m.group(2));
            }
        }
        return hosts.stream().allMatch(this::internalHost) && senders.stream().allMatch(HomeNetwork::internalAddress);
    }

    /** Name oder Adresse, wie im Browser eingegeben (mit oder ohne Port). */
    boolean internalHost(String hostHeader) {
        String host = stripPort(hostHeader).toLowerCase(Locale.ROOT);
        if (host.isEmpty()) return false;
        if (extraHosts.contains(host) || host.equals("localhost")) return true;
        if (looksLikeAddress(host)) return internalAddress(host);
        if (!host.contains(".")) return true; // „spiekeroog“: nur im lokalen Netz auflösbar
        return INTERNAL_SUFFIXES.stream().anyMatch(host::endsWith);
    }

    /** 10.x, 172.16–31.x, 192.168.x, 127.x, 169.254.x, ::1, fe80::/10, fc00::/7. */
    static boolean internalAddress(String address) {
        String a = stripPort(address);
        if (a.isEmpty() || !looksLikeAddress(a)) return false;
        try {
            InetAddress ip = InetAddress.getByName(a); // nur Literale, keine Namensauflösung
            if (ip.isLoopbackAddress() || ip.isSiteLocalAddress() || ip.isLinkLocalAddress()) return true;
            byte[] b = ip.getAddress();
            return b.length == 16 && (b[0] & 0xfe) == 0xfc;
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static boolean looksLikeAddress(String host) {
        return host.matches("[0-9.]+") || host.contains(":");
    }

    /** „[fd00::1]:8080“ → „fd00::1“, „192.168.178.10:8080“ → „192.168.178.10“. */
    static String stripPort(String value) {
        String v = value == null ? "" : value.strip();
        if (v.startsWith("[")) {
            int end = v.indexOf(']');
            return end < 0 ? v.substring(1) : v.substring(1, end);
        }
        int colon = v.indexOf(':');
        if (colon >= 0 && colon == v.lastIndexOf(':')) return v.substring(0, colon); // Name/IPv4 mit Port
        return v; // IPv6 ohne Klammern oder ohne Port
    }

    private static List<String> split(String value) {
        List<String> parts = new ArrayList<>();
        for (String part : value.split(",")) {
            if (!part.isBlank()) parts.add(part.strip());
        }
        return parts;
    }

    private static List<String> headers(HttpServletRequest request, String name) {
        var values = request.getHeaders(name);
        return values == null ? List.of() : Collections.list(values);
    }

    private static HttpServletRequest unwrap(HttpServletRequest request) {
        ServletRequest current = request;
        while (current instanceof ServletRequestWrapper wrapper && wrapper.getRequest() instanceof HttpServletRequest) {
            current = wrapper.getRequest();
        }
        return (HttpServletRequest) current;
    }
}
