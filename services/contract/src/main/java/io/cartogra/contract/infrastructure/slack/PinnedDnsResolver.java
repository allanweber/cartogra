package io.cartogra.contract.infrastructure.slack;

import io.cartogra.contract.config.NotificationWebhookProperties;
import org.apache.hc.client5.http.DnsResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

/**
 * Resolves a webhook host one time and refuses blocked addresses. The HTTP client connects only to the returned
 * addresses, so a DNS rebind cannot change the target after the check.
 */
@Component
public class PinnedDnsResolver implements DnsResolver {

    /** The lookup of one host name. A test replaces it with a fake DNS. */
    @FunctionalInterface
    public interface Lookup {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private final NotificationWebhookProperties webhookProperties;
    private final Lookup lookup;

    @Autowired
    public PinnedDnsResolver(NotificationWebhookProperties webhookProperties) {
        this(webhookProperties, InetAddress::getAllByName);
    }

    public PinnedDnsResolver(NotificationWebhookProperties webhookProperties, Lookup lookup) {
        this.webhookProperties = webhookProperties;
        this.lookup = lookup;
    }

    @Override
    public InetAddress[] resolve(String host) {
        boolean localHost = host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1");
        if (localHost && !webhookProperties.allowLocalWebhooks()) {
            throw new BlockedDestinationException("Local webhook destinations are disabled");
        }
        InetAddress[] addresses;
        try {
            addresses = lookup.resolve(host);
        } catch (UnknownHostException _) {
            throw new BlockedDestinationException("Webhook host cannot be resolved");
        }
        if (addresses.length == 0) {
            throw new BlockedDestinationException("Webhook host cannot be resolved");
        }
        boolean allowed = localHost
                ? Arrays.stream(addresses).allMatch(InetAddress::isLoopbackAddress)
                : Arrays.stream(addresses).noneMatch(PinnedDnsResolver::isBlocked);
        if (!allowed) {
            throw new BlockedDestinationException("Webhook host resolves to a blocked address");
        }
        return addresses;
    }

    @Override
    public String resolveCanonicalHostname(String host) {
        return host;
    }

    static boolean isBlocked(InetAddress address) {
        if (address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isAnyLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            return isBlockedIpv4(b);
        }
        return isBlockedIpv6(b);
    }

    private static boolean isBlockedIpv4(byte[] b) {
        int b0 = b[0] & 0xff;
        int b1 = b[1] & 0xff;
        int b2 = b[2] & 0xff;
        return b0 == 0
                || (b0 == 100 && (b1 & 0xc0) == 64)
                || (b0 == 192 && b1 == 0 && b2 == 0)
                || (b0 == 198 && (b1 & 0xfe) == 18)
                || (b0 & 0xf0) == 0xf0;
    }

    private static boolean isBlockedIpv6(byte[] b) {
        boolean uniqueLocal = (b[0] & 0xfe) == 0xfc;
        boolean sixToFour = b[0] == 0x20 && b[1] == 0x02;
        boolean nat64 = b[0] == 0x00 && b[1] == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b
                && ((b[4] == 0 && b[5] == 0 && allZero(b, 6, 12)) || (b[4] == 0 && b[5] == 1));
        return uniqueLocal || sixToFour || nat64;
    }

    private static boolean allZero(byte[] b, int from, int to) {
        for (int i = from; i < to; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return true;
    }
}
