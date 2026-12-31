package com.waris.lending.platform.event;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin.NewTopics;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@Profile("!job")
@EnableScheduling
class MessagingConfig {

    private static final int PARTITIONS = 3;
    private static final int ANY_PARTITION = -1;

    @Bean
    NewTopics topics() {
        return new NewTopics(topic(Topics.PAYOUT_REQUESTED), topic(Topics.PAYMENT_SETTLED),
                topic(Topics.LOAN_DISBURSED),
                topic(Topics.PAYOUT_REQUESTED + Topics.DEAD_LETTER_SUFFIX),
                topic(Topics.PAYMENT_SETTLED + Topics.DEAD_LETTER_SUFFIX),
                topic(Topics.LOAN_DISBURSED + Topics.DEAD_LETTER_SUFFIX));
    }

    /** Waits 0.5, 1, 2 ... seconds between tries, then sets the event aside so that it does not block the others. */
    @Bean
    CommonErrorHandler errorHandler(KafkaTemplate<String, String> kafka,
            @Value("${lending.events.retries:6}") int retries) {
        var recoverer = new DeadLetterPublishingRecoverer(kafka,
                (failed, ex) -> new TopicPartition(failed.topic() + Topics.DEAD_LETTER_SUFFIX, ANY_PARTITION));
        var waits = new ExponentialBackOffWithMaxRetries(retries);
        waits.setInitialInterval(500);
        waits.setMultiplier(2);
        return new DefaultErrorHandler(recoverer, waits);
    }

    private static NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(PARTITIONS).build();
    }

}
