package com.ledgerpay.sandbox;

import com.ledgerpay.account.Account;
import com.ledgerpay.account.AccountService;
import com.ledgerpay.account.SystemAccounts;
import com.ledgerpay.wallet.WalletService;
import com.ledgerpay.webhook.WebhookEndpoint;
import com.ledgerpay.webhook.WebhookService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Gives every visitor of the live demo their own small set of accounts, so they
 * explore real processing on data nobody else touches. Money enters a sandbox
 * the normal way: a deposit from EXTERNAL_BANK through the ledger.
 */
@Service
public class SandboxService {

    private final AccountService accounts;
    private final WalletService wallet;
    private final WebhookService webhooks;
    private final SystemAccounts systemAccounts;
    private final String currency;
    private final String receiverUrl;

    public SandboxService(AccountService accounts, WalletService wallet, WebhookService webhooks,
                          SystemAccounts systemAccounts,
                          @Value("${ledgerpay.default-currency}") String currency,
                          @Value("${ledgerpay.public-base-url}") String publicBaseUrl) {
        this.accounts = accounts;
        this.wallet = wallet;
        this.webhooks = webhooks;
        this.systemAccounts = systemAccounts;
        this.currency = currency;
        this.receiverUrl = publicBaseUrl + "/demo/webhooks/receive";
    }

    public record SandboxAccount(Account account, UUID webhookEndpointId) {
    }

    /** "You" with INR 5,000, a friend with INR 1,000, and a merchant whose webhooks go to the demo receiver. */
    @Transactional
    public Map<String, SandboxAccount> create() {
        Map<String, SandboxAccount> sandbox = new LinkedHashMap<>();
        sandbox.put("customer", account("You", 500_000, null));
        sandbox.put("friend", account("Riya (friend)", 100_000, null));
        sandbox.put("merchant", account("Corner Café", 0, 0));
        return sandbox;
    }

    /**
     * @param webhookFailTimes null = no webhook endpoint; 0 = healthy endpoint;
     *                         n = the demo receiver fails the first n attempts of each event
     */
    @Transactional
    public SandboxAccount account(String name, long deposit, Integer webhookFailTimes) {
        Account account = accounts.createUserAccount(name, currency);
        if (deposit > 0) {
            wallet.deposit(account.getId(), deposit, "SBX-" + UUID.randomUUID());
        }
        UUID endpointId = null;
        if (webhookFailTimes != null) {
            String url = webhookFailTimes > 0 ? receiverUrl + "?failTimes=" + webhookFailTimes : receiverUrl;
            WebhookEndpoint endpoint = webhooks.register(account.getId(), url);
            endpointId = endpoint.getId();
        }
        return new SandboxAccount(accounts.get(account.getId()), endpointId);
    }

    public Map<String, UUID> systemAccountIds() {
        Map<String, UUID> ids = new LinkedHashMap<>();
        for (String code : SystemAccounts.ALL) {
            ids.put(code, systemAccounts.get(code, currency).getId());
        }
        return ids;
    }
}
