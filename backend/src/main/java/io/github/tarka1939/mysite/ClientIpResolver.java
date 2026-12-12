package io.github.tarka1939.mysite;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.StringJoiner;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Works out which address a request should be rate-limited against when the application sits
 * behind one or more reverse proxies (issue #168).
 *
 * <h2>Why this exists</h2>
 * {@code getRemoteAddr()} is the address of whatever opened the TCP connection. Direct from the
 * internet that is the visitor; behind a proxy it is the <em>proxy</em>, identically for every
 * request on the internet. That collapses every per-IP limiter into a single global bucket --
 * there are five, listed on {@link InMemoryRateLimiter}, among them {@code AuthService}'s 5
 * logins/15min -- and makes every visitor one in the analytics count. Any stranger could then
 * lock the owner out of the admin panel, silence the contact form, or block the password-reset
 * path that is the way back in from the first.
 *
 * <h2>Why it is conditional, and fails to {@code getRemoteAddr()}</h2>
 * Forwarded headers are caller-controlled: anyone can put {@code X-Forwarded-For: 1.2.3.4} on a
 * request. Trusting one unconditionally is <em>worse</em> than the collapsed bucket, because a
 * forged header with a fresh value per request defeats rate limiting entirely rather than merely
 * globalising it. So a forwarded header is read only when the request's immediate peer -- the
 * address that actually opened the connection, which no caller can forge -- matches a configured
 * trusted proxy. Every other path, including "no configuration at all", returns
 * {@code getRemoteAddr()}, i.e. exactly the pre-#168 behaviour. That is the fail-safe direction
 * per CLAUDE.md's "fails closed, never open".
 *
 * <h2>Where the truth lives in a two-proxy chain</h2>
 * The deployed shape is {@code visitor -> Cloudflare -> Mikrus nginx -> app}, so
 * {@code X-Forwarded-For} arrives with more than one entry and neither end of it is the visitor:
 * <ul>
 *   <li>Cloudflare <em>appends</em> the address it saw to any inbound {@code X-Forwarded-For},
 *       so a value the visitor invented survives to the <strong>left</strong> of the real one.
 *       The first (leftmost) entry is therefore attacker-controlled and must never be used --
 *       this is the classic "take the first element" mistake.</li>
 *   <li>The Mikrus nginx then appends <em>its</em> peer, the Cloudflare edge node. The last
 *       (rightmost) entry is therefore a Cloudflare address, not a visitor: keying on it would
 *       bucket the whole internet into the handful of edge nodes serving this site -- nearly as
 *       bad as the bug being fixed.</li>
 * </ul>
 * With {@code N} trusted proxies in front, each appending the peer it saw, the visitor is the
 * {@code N}th entry counted <strong>from the right</strong>: {@code [forged..., visitor,
 * cf-edge]} with {@code N=2} resolves to {@code visitor}. Counting from the right is what makes
 * it unforgeable -- a caller can only prepend entries, and prepending shifts nothing at the
 * right-hand end. Counting from the left is forgeable by construction. If the list is shorter
 * than {@code N} (a proxy that overwrites instead of appending, or a hop removed), the index
 * falls off the front and this degrades to {@code getRemoteAddr()} rather than guessing.
 *
 * <p>The "rightmost entry that is not itself a known proxy" rule used by Tomcat's
 * {@code RemoteIpValve} is not usable here: it would need every Cloudflare edge address in the
 * trusted set, and that list is large, changes, and is not something this application can keep
 * current. A hop count expresses the same fact -- how many proxies are in front -- with a number
 * the operator knows.
 *
 * <h2>The {@code client-ip-header} property</h2>
 * Cloudflare also sets {@code CF-Connecting-IP}, overwriting any client-supplied value, to the
 * single address it saw. Where that header is configured it is preferred over
 * {@code X-Forwarded-For}: it is set by the <em>outermost</em> proxy, is single-valued, and so
 * needs no position arithmetic -- it survives an inner proxy that overwrites
 * {@code X-Forwarded-For} instead of appending, which is the one case the hop count cannot
 * recover from. The header name is configurable rather than a hardcoded {@code CF-Connecting-IP}
 * so that dropping or changing CDN is a config change. It is subject to the same trusted-peer
 * gate: off the proxy path it is exactly as forgeable as anything else.
 *
 * <h2>What this does not defend against, and how this class makes it worse</h2>
 * A caller who reaches the app <em>through</em> a trusted proxy while bypassing Cloudflare -- by
 * addressing the Mikrus node directly with the right {@code Host}, and the origin hostname is
 * published in this repository -- can forge either header, and no configuration here changes that.
 * Both mechanisms are equally exposed to it, which is why offering the second one costs nothing.
 *
 * <p><strong>Say the consequence plainly, because this class changes its direction.</strong>
 * Before, such a caller shared the one global bucket with everybody else and was still capped at 5
 * login attempts per 15 minutes. After, a fresh {@code CF-Connecting-IP} per request yields a
 * fresh bucket per request, so the cap on password guessing against the single admin account
 * becomes <em>unlimited</em>. That is a real regression for that one attack path, accepted because
 * the alternative -- keeping the collapsed bucket -- hands any stranger on the internet a
 * five-request lockout of the owner, and because the bypass has an operational fix while the
 * collapsed bucket does not. Closing it is an ingress concern (accept only Cloudflare's ranges at
 * the edge); the ufw rule restricting port 8080 to the Mikrus {@code /64}s does <em>not</em> close
 * it, since a bypassing request still arrives from a Mikrus node. Recorded rather than hidden.
 *
 * <p>A second limit, left out of #168 and closed by #314: an IPv6 visitor holds a {@code /64} or
 * larger, so rotating the low bits gave a fresh bucket per address with no forgery at all, and
 * "login is rate-limited at 5 per 15 minutes" was never true for IPv6 clients before #314. Every
 * limit and count now keys on {@link #resolveNetwork}, which is the {@code /64}; what is left is a
 * client holding a larger block, which {@link #networkOf} describes.
 *
 * <h2>Why not {@code server.forward-headers-strategy}</h2>
 * Spring Boot's {@code NATIVE}/{@code FRAMEWORK} strategies rewrite {@code getRemoteAddr()} for
 * every request, and with it the scheme and host used to build URLs -- a much wider blast radius
 * than the rate limits and the visitor count that actually need this. They also cannot express
 * either rule above: {@code RemoteIpValve}'s {@code internalProxies} is a regex over the entries
 * it walks from the right, so it stops at the Cloudflare edge address, and it has no notion of
 * {@code CF-Connecting-IP}. The strategy is deliberately left at its default ({@code NONE}); do
 * not enable it alongside this class, or the peer check below starts comparing against an
 * already-rewritten address and stops meaning what it says.
 */
@Component
public class ClientIpResolver {

    static final String X_FORWARDED_FOR = "X-Forwarded-For";

    /** The bytes of an IPv6 address that name its {@code /64}; networkOf zeroes the rest. */
    private static final int IPV6_NETWORK_BYTES = 8;

    private final List<IpAddressMatcher> trustedProxies;
    private final String clientIpHeader;
    private final int trustedHopCount;

    public ClientIpResolver(
        @Value("${app.forwarded-headers.trusted-proxies:}") String trustedProxies,
        @Value("${app.forwarded-headers.client-ip-header:}") String clientIpHeader,
        @Value("${app.forwarded-headers.trusted-hop-count:0}") int trustedHopCount
    ) {
        List<String> cidrs = splitToList(trustedProxies);
        this.clientIpHeader = StringUtils.hasText(clientIpHeader) ? clientIpHeader.trim() : null;
        this.trustedHopCount = trustedHopCount;

        // Fail fast on config that is present but WRONG; degrade only on config that is absent
        // (CLAUDE.md's config-validation rule, and the same distinction application.yml already
        // draws between app.jwt.secret and RESEND_API_KEY). All three properties unset is the
        // designed no-op: no proxy, no forwarded headers, getRemoteAddr() exactly as before.
        if (trustedHopCount < 0) {
            throw new IllegalStateException(
                "app.forwarded-headers.trusted-hop-count must not be negative; got " + trustedHopCount);
        }
        boolean hasSource = this.clientIpHeader != null || trustedHopCount > 0;
        if (hasSource && cidrs.isEmpty()) {
            throw new IllegalStateException(
                "app.forwarded-headers.client-ip-header/trusted-hop-count are set but "
                    + "app.forwarded-headers.trusted-proxies is empty: no peer would ever be trusted, so "
                    + "the forwarded headers would be silently ignored and every per-IP rate "
                    + "limiter would stay collapsed onto one bucket. Set trusted-proxies, or clear "
                    + "the other two.");
        }
        if (!hasSource && !cidrs.isEmpty()) {
            throw new IllegalStateException(
                "app.forwarded-headers.trusted-proxies is set but neither client-ip-header nor "
                    + "trusted-hop-count is: nothing would read a forwarded header, so the trusted-proxy "
                    + "list would have no effect. Set one of them, or clear trusted-proxies.");
        }

        List<IpAddressMatcher> matchers = new ArrayList<>(cidrs.size());
        for (String cidr : cidrs) {
            matchers.add(matcherFor(cidr));
        }
        this.trustedProxies = List.copyOf(matchers);
    }

    /**
     * The client this request counts against, for every per-client rate limit and for the
     * analytics visitor count: {@link #resolve}'s address, with an IPv6 address reduced to its
     * {@code /64} (#314). Callers outside this package have only this, so none of them can key on
     * a full IPv6 address by mistake.
     */
    public String resolveNetwork(HttpServletRequest request) {
        return networkOf(resolve(request));
    }

    /**
     * The address this request should be attributed to: the forwarded client address when the
     * peer is a trusted proxy and a usable one was forwarded, otherwise the peer's own address.
     *
     * <p>Package-private on purpose, since #314: nothing should key on this directly. Use
     * {@link #resolveNetwork}.
     */
    String resolve(HttpServletRequest request) {
        String peerAddress = request.getRemoteAddr();
        if (!isTrustedProxy(peerAddress)) {
            // Includes the unconfigured case, and is the whole trust boundary: a request that did
            // not arrive from a proxy speaks only for itself, whatever headers it carries.
            return peerAddress;
        }
        if (clientIpHeader != null) {
            String forwarded = canonicalAddressOrNull(request.getHeader(clientIpHeader));
            if (forwarded != null) {
                return forwarded;
            }
        }
        if (trustedHopCount > 0) {
            String forwarded = fromForwardedFor(allForwardedForValues(request));
            if (forwarded != null) {
                return forwarded;
            }
        }
        return peerAddress;
    }

    /**
     * Every {@code X-Forwarded-For} line, joined with commas.
     *
     * <p>{@code getHeader} would return only the FIRST line, and a proxy is free to append a
     * second line rather than extend the first -- RFC 7230 makes repeated lines of a list-valued
     * header exactly equivalent to one comma-separated line. Dropping the later lines would
     * shorten the list, and because the client is indexed from the RIGHT, a shorter list silently
     * shifts which entry is read. Not exploitable on the chain as documented, where both proxies
     * extend the single line; joining is unconditionally safe and removes the question.
     */
    private static String allForwardedForValues(HttpServletRequest request) {
        Enumeration<String> lines = request.getHeaders(X_FORWARDED_FOR);
        // The servlet spec says this is an empty Enumeration, never null, when the header is
        // absent; the guard is belt and braces and keeps test doubles from having to know that.
        if (lines == null) {
            return null;
        }
        StringJoiner joined = new StringJoiner(",");
        while (lines.hasMoreElements()) {
            joined.add(lines.nextElement());
        }
        return joined.toString();
    }

    private String fromForwardedFor(String headerValue) {
        if (!StringUtils.hasText(headerValue)) {
            return null;
        }
        String[] entries = headerValue.split(",");
        // Counted from the right -- see the class javadoc. Not entries[0], which a caller can
        // prepend at will, and not entries[length - 1], which is the innermost proxy's own peer.
        int index = entries.length - trustedHopCount;
        if (index < 0) {
            // Fewer entries than there are proxies in front, so no entry can be the client. A
            // misconfigured hop count, or a proxy that overwrites rather than appends, lands here;
            // both must degrade rather than settle for some other element.
            return null;
        }
        return canonicalAddressOrNull(entries[index]);
    }

    private boolean isTrustedProxy(String peerAddress) {
        if (peerAddress == null) {
            return false;
        }
        for (IpAddressMatcher matcher : trustedProxies) {
            if (matcher.matches(peerAddress)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Parses an address literal and returns its canonical text form, or null if it is not one.
     *
     * <p>{@code InetAddress.ofLiteral} rather than {@code InetAddress.getByName}: the latter
     * falls back to a DNS lookup for anything that is not a literal, which would turn a hostile
     * header value into an outbound resolver request on the request thread.
     *
     * <p>Canonicalised so that two spellings of one IPv6 address cannot become two rate-limit
     * buckets. Applied here only to forwarded values, not to {@code getRemoteAddr()}, which the
     * container already reports in canonical form; {@link #networkOf} re-parses whichever one
     * {@link #resolve} returns, so the key is canonical either way. (This also used to say that
     * re-encoding the peer address would change every stored
     * {@code contact_message.requester_ip_hash}. Nothing derived from an address is stored since
     * #309, so a change here would now only move in-memory buckets, which a restart empties
     * anyway.)
     */
    private static String canonicalAddressOrNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return InetAddress.ofLiteral(trimmed).getHostAddress();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * One client, as the rate limits and the analytics visitor count see it (#314): an IPv4
     * address as it is, and an IPv6 address reduced to its {@code /64}.
     *
     * <p>An IPv6 subscriber is given a {@code /64} or more, not one address, and the device picks
     * the low 64 bits itself. RFC 4941 temporary addresses are on by default on most desktop and
     * phone systems and change on their own, so keyed on the full address one ordinary visitor was
     * several analytics visitors in a day, and anyone could have as many rate-limit buckets as
     * they liked without forging anything. Keyed on the {@code /64}, one home or office network is
     * one client, which is what an IPv4 NAT already makes it. A client holding a {@code /56} or a
     * {@code /48} can still spread across 256 or 65,536 keys: the {@code /64} is the smallest block
     * a subscriber is normally given, so it is the largest prefix that does not usually merge
     * unrelated customers. Hosts that hand each customer one address out of a shared {@code /64},
     * VPN exits and public Wi-Fi are the exception: their users share a key, as behind IPv4 NAT.
     *
     * <p>An IPv4-mapped address ({@code ::ffff:192.0.2.1}) is the IPv4 client it carries, and gets
     * that client's key rather than the {@code /64} every mapped address would share.
     * {@link InetAddress#ofLiteral} already returns an {@link java.net.Inet4Address} for one. The
     * other forms that embed an IPv4 address (IPv4-compatible, NAT64 {@code 64:ff9b::/96}, Teredo)
     * are not unwrapped, so every client behind one of them shares its {@code /64}. None is
     * expected to reach the app on the documented chain, where Cloudflare reports the real source.
     *
     * <p>Anything that is not an address literal is returned unchanged and keys on itself, as it
     * did before: it can only be a peer string the container reports in some unexpected form, and
     * merging such peers into one key is not this method's call to make.
     */
    static String networkOf(String address) {
        if (address == null) {
            return null;
        }
        InetAddress parsed;
        try {
            parsed = InetAddress.ofLiteral(address);
        } catch (IllegalArgumentException e) {
            return address;
        }
        if (!(parsed instanceof Inet6Address)) {
            return parsed.getHostAddress();
        }
        byte[] bytes = parsed.getAddress();
        Arrays.fill(bytes, IPV6_NETWORK_BYTES, bytes.length, (byte) 0);
        try {
            // The suffix keeps a network key from reading as the address of one host.
            return InetAddress.getByAddress(bytes).getHostAddress() + "/64";
        } catch (UnknownHostException e) {
            // Thrown only for a length other than 4 or 16 bytes, and these are 16.
            throw new IllegalStateException("unreachable: an IPv6 address is 16 bytes", e);
        }
    }

    /**
     * Validates here rather than leaning on {@link IpAddressMatcher}'s constructor, so that a
     * typo'd CIDR is a boot failure naming the offending entry regardless of how strict that
     * constructor happens to be in a given Spring Security version.
     */
    private static IpAddressMatcher matcherFor(String cidr) {
        String address = cidr;
        int slash = cidr.indexOf('/');
        if (slash >= 0) {
            address = cidr.substring(0, slash);
            String prefix = cidr.substring(slash + 1);
            int prefixLength;
            try {
                prefixLength = Integer.parseInt(prefix);
            } catch (NumberFormatException e) {
                throw new IllegalStateException(
                    "app.forwarded-headers.trusted-proxies entry has a non-numeric prefix length: " + cidr, e);
            }
            int maxPrefix = address.indexOf(':') >= 0 ? 128 : 32;
            // A /0 is "*" written in another notation, and it gets the same answer SecurityConfig
            // gives a wildcard CORS origin: refused, loudly, at startup. Accepting it would make
            // every caller a trusted proxy, so a forged forwarded header would become a total and
            // silent bypass of per-IP rate limiting -- the exposure this list exists to prevent,
            // reachable from one env-var typo. Rejected separately from the range check below
            // because the range check's message ("outside 0-32") would read as though 0 were fine.
            //
            // This does not depend on which family a /0 is written in. Spring Security 7.1.0 and
            // 7.1.1 matched across families, so 0.0.0.0/0 matched IPv6 peers too and "we only
            // speak v6, a v4 /0 can't match anything" was wrong then. 7.1.3 restores
            // IpAddressMatcher's documented contract that a matcher answers only for its own
            // family (#352), but a /0 still trusts every caller of that family.
            if (prefixLength == 0) {
                throw new IllegalStateException(
                    "app.forwarded-headers.trusted-proxies must name specific proxies, never a /0 block "
                        + "that matches every address; got: " + cidr);
            }
            if (prefixLength < 0 || prefixLength > maxPrefix) {
                throw new IllegalStateException(
                    "app.forwarded-headers.trusted-proxies entry has a prefix length outside 0-" + maxPrefix
                        + ": " + cidr);
            }
        }
        if (canonicalAddressOrNull(address) == null) {
            throw new IllegalStateException(
                "app.forwarded-headers.trusted-proxies entry is not an IP address or CIDR block: " + cidr);
        }
        return new IpAddressMatcher(cidr);
    }

    private static List<String> splitToList(String commaSeparated) {
        if (!StringUtils.hasText(commaSeparated)) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (String part : commaSeparated.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                values.add(trimmed);
            }
        }
        return values;
    }
}
