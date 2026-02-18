package com.example.orderprocessor.service;

import com.example.orderprocessor.config.RabbitMQConfig;
import com.example.orderprocessor.model.OrderPlacedEvent;
import com.example.orderprocessor.model.OrderStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class OrderEventListener {

    private static final Logger log = LoggerFactory.getLogger(OrderEventListener.class);

    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final OrderProcessingService orderProcessingService;
    private final OrderEventPublisher orderEventPublisher;
    private final int maxRetries;

    private final Map<String, Integer> retryTracker = new ConcurrentHashMap<>();

    public OrderEventListener(
            ObjectMapper objectMapper,
            Validator validator,
            OrderProcessingService orderProcessingService,
            OrderEventPublisher orderEventPublisher,
            @Value("${app.order.max-retries:3}") int maxRetries
    ) {
        this.objectMapper = objectMapper;
        this.validator = validator;
        this.orderProcessingService = orderProcessingService;
        this.orderEventPublisher = orderEventPublisher;
        this.maxRetries = maxRetries;
    }

    @RabbitListener(queues = RabbitMQConfig.ORDER_PLACED_QUEUE, containerFactory = "rabbitListenerContainerFactory")
    public void onOrderPlaced(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();

        String body = new String(message.getBody());
        String orderId = null;

        try {
            OrderPlacedEvent event = parseAndValidate(body);
            orderId = event.orderId();

            log.info("Received OrderPlacedEvent orderId={} deliveryTag={} redelivered={}",
                    orderId, deliveryTag, message.getMessageProperties().getRedelivered());

            boolean shouldPublishProcessedEvent = orderProcessingService.processOrderPlacedEvent(event);
            if (shouldPublishProcessedEvent) {
                orderEventPublisher.publishOrderProcessedEvent(orderId, OrderStatus.PROCESSED);
            }

            retryTracker.remove(orderId);
            channel.basicAck(deliveryTag, false);
            log.info("ACK sent for orderId={} deliveryTag={}", orderId, deliveryTag);
        } catch (PermanentProcessingException ex) {
            log.error("Permanent failure. Routing to DLQ orderId={} error={}", orderId, ex.getMessage(), ex);
            if (orderId != null) {
                retryTracker.remove(orderId);
            }
            channel.basicNack(deliveryTag, false, false);
        } catch (TransientProcessingException ex) {
            String trackedKey = orderId == null ? body : orderId;
            int attempts = retryTracker.merge(trackedKey, 1, Integer::sum);
            boolean retry = attempts <= maxRetries;

            log.warn("Transient failure orderId={} attempt={}/{} retry={} error={}",
                    orderId, attempts, maxRetries, retry, ex.getMessage());

            if (!retry) {
                retryTracker.remove(trackedKey);
                channel.basicNack(deliveryTag, false, false);
                log.warn("Max retry exceeded. Routed to DLQ orderId={} deliveryTag={}", orderId, deliveryTag);
            } else {
                channel.basicNack(deliveryTag, false, true);
            }
        } catch (RuntimeException ex) {
            log.error("Unexpected processing failure. Routing to DLQ orderId={} error={}",
                    orderId, ex.getMessage(), ex);
            if (orderId != null) {
                retryTracker.remove(orderId);
            }
            channel.basicNack(deliveryTag, false, false);
        }
    }

    private OrderPlacedEvent parseAndValidate(String rawJson) {
        try {
            OrderPlacedEvent event = objectMapper.readValue(rawJson, OrderPlacedEvent.class);
            Set<ConstraintViolation<OrderPlacedEvent>> violations = validator.validate(event);
            if (!violations.isEmpty()) {
                throw new PermanentProcessingException("Invalid event payload: " + violations);
            }
            return event;
        } catch (JsonProcessingException ex) {
            throw new PermanentProcessingException("Malformed JSON event", ex);
        }
    }
}
