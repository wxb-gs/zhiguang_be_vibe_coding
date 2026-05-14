package com.tongji.points.mq;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class PointsRechargeProducer {

    private static final Logger log = LoggerFactory.getLogger(PointsRechargeProducer.class);

    private final RocketMQTemplate rocketMQTemplate;
    private final ObjectMapper objectMapper;

    public PointsRechargeProducer(RocketMQTemplate rocketMQTemplate, ObjectMapper objectMapper) {
        this.rocketMQTemplate = rocketMQTemplate;
        this.objectMapper = objectMapper;
    }

    public boolean sendRechargeMessageInTransaction(String orderNo) {
        try {
            String payload = objectMapper.writeValueAsString(Map.of("orderNo", orderNo));
            Message<String> message = MessageBuilder
                    .withPayload(payload)
                    .setHeader(RocketMQHeaders.TRANSACTION_ID, orderNo)
                    .build();

            rocketMQTemplate.sendMessageInTransaction(
                    PointsTopics.RECHARGE_TOPIC,
                    message,
                    orderNo
            );
            log.info("[事务消息] 半消息已发送 orderNo={}", orderNo);
            return true;
        } catch (JsonProcessingException e) {
            log.error("[事务消息] 消息序列化失败 orderNo={}", orderNo, e);
            return false;
        } catch (Exception e) {
            log.error("[事务消息] 半消息发送失败 orderNo={}", orderNo, e);
            return false;
        }
    }
}
