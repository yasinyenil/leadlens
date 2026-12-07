package dev.leadlens.shared.http;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Stops server-side request forgery. The URLs we fetch come from OpenStreetMap, Wikidata and CSV files, which anyone
 * can edit: a {@code website} tag pointing at {@code http://169.254.169.254/} or at a name that resolves to
 * {@code 127.0.0.1} must not make the crawler read the cloud metadata service, Postgres' neighbours or the JobRunr
 * dashboard and store the answer. Checked for every request and every redirect hop.
 *
 * <p>The check resolves the host and rejects it if <em>any</em> address is not a public unicast address. The JDK
 * caches lookups (30 s by default), so the connection that follows uses the address that was checked; a DNS rebinding
 * attack would have to beat that cache.
 */
@FunctionalInterface
public interface AddressGuard {

    /**
     * @throws BlockedAddressException if the URI must not be fetched
     */
    void check(URI uri);

    /** Public internet only: the guard for production. */
    static AddressGuard publicInternetOnly() {
        return AddressGuard::checkPublic;
    }

    /**
     * No restriction. Only for tests that talk to a stub server on localhost; never wire this into the application.
     */
    static AddressGuard unrestrictedForTests() {
        return uri -> {};
    }

    private static void checkPublic(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new BlockedAddressException(uri, "only http and https are fetched");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BlockedAddressException(uri, "no host");
        }
        String bare = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(bare);
        } catch (UnknownHostException e) {
            // Not ours to decide: the request itself will fail with a proper message.
            return;
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                throw new BlockedAddressException(uri, "resolves to a non-public address");
            }
        }
    }

    /** Whether an address is routable on the public internet (not loopback, private, link-local, CGNAT, ...). */
    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            return !(first == 0 // "this" network
                    || first == 100 && second >= 64 && second <= 127 // carrier-grade NAT, 100.64.0.0/10
                    || first == 192 && second == 0 && (b[2] & 0xff) == 0 // IETF protocol assignments
                    || first == 198 && (second == 18 || second == 19) // benchmarking
                    || first >= 240); // reserved and broadcast
        }
        if (address instanceof Inet6Address) {
            int first = b[0] & 0xff;
            if ((first & 0xfe) == 0xfc) {
                return false; // unique local, fc00::/7
            }
            if (isIpv4Mapped(b)) {
                try {
                    return isPublic(InetAddress.getByAddress(java.util.Arrays.copyOfRange(b, 12, 16)));
                } catch (UnknownHostException impossible) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static boolean isIpv4Mapped(byte[] b) {
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff;
    }
}
