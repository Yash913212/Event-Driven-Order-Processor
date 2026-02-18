package com.example.orderprocessor.service;

import com.example.orderprocessor.model.OrderEntity;
import com.example.orderprocessor.model.OrderPlacedEvent;
import com.example.orderprocessor.model.OrderStatus;
import com.example.orderprocessor.repository.OrderRepository;
import jakarta.transaction.Transactional;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;

@Service
public class OrderProcessingService {

    private static final Logger log = LoggerFactory.getLogger(OrderProcessingService.class);

    private final OrderRepository orderRepository;

    public OrderProcessingService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Transactional
    public boolean processOrderPlacedEvent(OrderPlacedEvent event) {
        try {
            Optional<OrderEntity> existing = orderRepository.findById(event.orderId());
            if (existing.isPresent() && existing.get().getStatus() == OrderStatus.PROCESSED) {
                log.info("Idempotent skip for already processed orderId={} status={}",
                        event.orderId(), existing.get().getStatus());
                return false;
            }

            OrderEntity order = existing.orElseGet(OrderEntity::new);
            if (order.getId() == null) {
                order.setId(event.orderId());
            }

            order.setProductId(event.productId());
            order.setCustomerId(event.customerId());
            order.setQuantity(event.quantity());
            order.setStatus(OrderStatus.PROCESSING);
            orderRepository.save(order);

            order.setStatus(OrderStatus.PROCESSED);
            orderRepository.save(order);

            log.info("Order processed successfully orderId={} status={}", event.orderId(), order.getStatus());
            return true;
        } catch (CannotAcquireLockException ex) {
            throw new TransientProcessingException(
                    "Transient database error while processing orderId=" + event.orderId(), ex);
        } catch (TransientDataAccessException | DataAccessResourceFailureException ex) {
            throw new TransientProcessingException(
                    "Transient database error while processing orderId=" + event.orderId(), ex);
        } catch (RuntimeException ex) {
            throw ex;
        }
    }

    @Transactional
    public void updateOrderStatus(String orderId, OrderStatus newStatus) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new PermanentProcessingException("Order not found for orderId=" + orderId));
        order.setStatus(newStatus);
        orderRepository.save(order);
    }
}
