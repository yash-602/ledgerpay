package com.ledgerpay.webhook;

import com.ledgerpay.common.BusinessRuleException;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;

/**
 * Guards against SSRF (Server-Side Request Forgery): without this check anyone
 * could register "http://169.254.169.254/..." or "http://localhost:5432" and make
 * our server send requests into its own private network.
 *
 * Checked when an endpoint is registered AND again before every delivery,
 * because the host's DNS record can change in between.
 */
@Component
public class WebhookUrlValidator {

    private final boolean allowPrivateHosts;

    public WebhookUrlValidator(WebhookProperties props) {
        this.allowPrivateHosts = props.allowPrivateHosts();
    }

    public URI validate(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new BusinessRuleException("Webhook URL is not a valid URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new BusinessRuleException("Webhook URL must use http or https");
        }
        if (uri.getHost() == null) {
            throw new BusinessRuleException("Webhook URL must include a host");
        }
        if (uri.getUserInfo() != null) {
            throw new BusinessRuleException("Webhook URL must not contain credentials");
        }
        if (!allowPrivateHosts) {
            rejectPrivateAddresses(uri.getHost());
        }
        return uri;
    }

    private static void rejectPrivateAddresses(String host) {
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new BusinessRuleException("Webhook host does not resolve: " + host);
        }
        for (InetAddress address : addresses) {
            if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                    || address.isAnyLocalAddress() || address.isMulticastAddress() || isUniqueLocalIpv6(address)) {
                throw new BusinessRuleException("Webhook URL must not point to a private or internal address");
            }
        }
    }

    /** fc00::/7, the IPv6 equivalent of 10.x / 192.168.x. */
    private static boolean isUniqueLocalIpv6(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
    }
}
