package com.agentgate.domain.audit;

import com.agentgate.events.LimitBreachedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Observer listening for LimitBreachedEvent to persist alert records and surface them in the Admin Console (FR6).
 */
@Service
public class LimitBreachAlertService {

    private static final Logger log = LoggerFactory.getLogger(LimitBreachAlertService.class);

    private final LimitBreachAlertRepository repository;

    public LimitBreachAlertService(LimitBreachAlertRepository repository) {
        this.repository = repository;
    }

    @EventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onLimitBreached(LimitBreachedEvent event) {
        log.warn("[SECURITY ALERT] Limit breach type={} agent={} tool={} detail={}",
                event.getLimitType(), event.getAgentId(), event.getToolName(), event.getDetail());
        LimitBreachAlert alert = new LimitBreachAlert();
        alert.setAgentId(event.getAgentId());
        alert.setToolName(event.getToolName());
        alert.setLimitType(event.getLimitType());
        alert.setDetail(event.getDetail());
        repository.save(alert);
    }

    public List<LimitBreachAlert> recentAlerts() {
        return repository.findTop20ByOrderByOccurredAtDesc();
    }

    public long totalCount() {
        return repository.count();
    }
}
