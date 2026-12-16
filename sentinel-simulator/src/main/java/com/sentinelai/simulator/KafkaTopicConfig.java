package com.sentinelai.simulator;

import com.sentinelai.common.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicConfig {
    @Bean NewTopic metricsTopic() { return TopicBuilder.name(Topics.METRICS).partitions(1).replicas(1).build(); }
    @Bean NewTopic logsTopic() { return TopicBuilder.name(Topics.LOGS).partitions(1).replicas(1).build(); }
    @Bean NewTopic anomaliesTopic() { return TopicBuilder.name(Topics.ANOMALIES).partitions(1).replicas(1).build(); }
}
