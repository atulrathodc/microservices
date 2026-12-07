package com.ecommerce.product.config;

import com.ecommerce.events.KafkaTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaConfig {

    @Bean
    public NewTopic productEventsTopic() {
        return TopicBuilder.name(KafkaTopics.PRODUCT_EVENTS)
                .partitions(3)
                .replicas(1)
                .build();
    }
}
