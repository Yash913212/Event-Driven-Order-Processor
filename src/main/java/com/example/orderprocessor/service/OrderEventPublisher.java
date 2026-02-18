package com.example.orderprocessor.service;

import com.example.orderprocessor.config.RabbitMQConfig;
import com.example.orderprocessor.model.OrderProcessedEvent;
import com.example.orderprocessor.model.OrderStatus;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
public class OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(OrderEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public OrderEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publishOrderProcessedEvent(String orderId, OrderStatus status) {
        OrderProcessedEvent event = new OrderProcessedEvent(orderId, status.name(), Instant.now());
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.ORDER_EVENTS_EXCHANGE,
                RabbitMQConfig.ORDER_PROCESSED_ROUTING_KEY,
                event
        );
        log.info("Published OrderProcessedEvent orderId={} status={} routingKey={}",
                orderId, status, RabbitMQConfig.ORDER_PROCESSED_ROUTING_KEY);
    }
}
