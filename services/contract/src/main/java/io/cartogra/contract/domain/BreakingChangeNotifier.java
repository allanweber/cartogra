package io.cartogra.contract.domain;

import io.cartogra.contract.config.NotificationWebhookProperties;
import io.cartogra.contract.infrastructure.email.EmailSender;
import io.cartogra.contract.infrastructure.slack.WebhookSender;
import io.cartogra.contract.repository.NotificationRuleRepository;
import io.cartogra.contract.repository.ServiceProjectionRepository;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Sends a breaking check to every enabled matching Notification Rule, in the fixed destination order. */
@Service
public class BreakingChangeNotifier {

    private static final Logger log = LoggerFactory.getLogger(BreakingChangeNotifier.class);

    private final NotificationRuleRepository ruleRepository;
    private final WebhookSender webhookSender;
    private final EmailSender emailSender;
    private final ServiceProjectionRepository serviceRepository;
    private final NotificationWebhookProperties notificationProperties;

    public BreakingChangeNotifier(NotificationRuleRepository ruleRepository,
                                  WebhookSender webhookSender, EmailSender emailSender,
                                  ServiceProjectionRepository serviceRepository,
                                  NotificationWebhookProperties notificationProperties) {
        this.ruleRepository = ruleRepository;
        this.webhookSender = webhookSender;
        this.emailSender = emailSender;
        this.serviceRepository = serviceRepository;
        this.notificationProperties = notificationProperties;
    }

    /** Loads the tenant-wide rule and the Service rule in one query, then sends their enabled destinations. */
    public void notifyBreaking(UUID tenantId, UUID serviceId, @Nullable UUID contractId, String serviceName,
                               UUID checkId, CheckResult result) {
        BreakingChangeMessage message = BreakingChangeMessage.render(serviceName, contractId, result,
                notificationProperties.baseUrl());
        for (NotificationRule rule : ruleRepository.findMatching(tenantId, serviceId)) {
            try {
                sendToRule(tenantId, rule, checkId, message);
            } catch (RuntimeException e) {
                log.error("Notification delivery failed for rule {} of check {}", rule.id(), checkId, e);
            }
        }
    }

    /** Tests only the saved rule; the caller refuses a disabled rule before this method runs. */
    public List<DeliveryAttempt> testRule(UUID tenantId, NotificationRule rule) {
        String serviceName = rule.serviceId() == null ? "all services"
                : serviceRepository.findName(tenantId, rule.serviceId()).orElse(rule.serviceId().toString());
        BreakingChangeMessage message = BreakingChangeMessage.test(serviceName, null, notificationProperties.baseUrl());
        return sendToRule(tenantId, rule, null, message);
    }

    private List<DeliveryAttempt> sendToRule(UUID tenantId, NotificationRule rule, @Nullable UUID checkId,
                                             BreakingChangeMessage message) {
        List<DeliveryAttempt> rows = new ArrayList<>();
        if (!rule.enabled()) {
            return rows;
        }
        if (rule.slackWebhookUrl() != null) {
            rows.addAll(webhookSender.send(tenantId, rule.id(), checkId, DeliveryAttempt.SLACK,
                    rule.slackWebhookUrl(), message.slackText()));
        }
        if (rule.teamsWebhookUrl() != null) {
            rows.addAll(webhookSender.send(tenantId, rule.id(), checkId, DeliveryAttempt.TEAMS,
                    rule.teamsWebhookUrl(), message.teamsText()));
        }
        for (String email : rule.emailAddresses()) {
            rows.addAll(emailSender.send(tenantId, rule.id(), checkId, email, message.emailText()));
        }
        return rows;
    }
}
