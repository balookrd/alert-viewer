package com.alertviewer.repository;

import com.alertviewer.config.InstanceColumnResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnBean(AlertRepository.class)
public class EnvBackfillInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EnvBackfillInitializer.class);

    private final AlertRepository alertRepository;
    private final InstanceColumnResolver instanceColumnResolver;

    public EnvBackfillInitializer(AlertRepository alertRepository, InstanceColumnResolver instanceColumnResolver) {
        this.alertRepository = alertRepository;
        this.instanceColumnResolver = instanceColumnResolver;
    }

    @Override
    public void run(ApplicationArguments args) {
        int updated = alertRepository.recomputeEnvironments(instanceColumnResolver);
        if (updated > 0) {
            log.info("Synchronized stored env column for {} existing alert records", updated);
        }
    }
}
