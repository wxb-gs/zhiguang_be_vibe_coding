package com.tongji.points.mapper;

import com.tongji.points.model.*;
import org.junit.jupiter.api.*;
import org.mybatis.spring.boot.test.autoconfigure.MybatisTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@MybatisTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PointsMapperIT {

    @Autowired private PointsAccountMapper accountMapper;
    @Autowired private PointsTransactionMapper transactionMapper;
    @Autowired private PointsRuleMapper ruleMapper;
    @Autowired private PointsRechargePlanMapper planMapper;
    @Autowired private PointsRechargeOrderMapper orderMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.execute("DELETE FROM points_transaction WHERE user_id BETWEEN 99001 AND 99009");
        jdbcTemplate.execute("DELETE FROM points_account WHERE user_id BETWEEN 99001 AND 99009");
    }

    // ==================== SQL-01: deductPoints 乐观锁成功 ====================
    @Test
    @Order(1)
    void shouldDeductWithOptimisticLock() {
        Long uid = 99001L;
        ensureAccount(uid, 100);
        PointsAccount acc = accountMapper.findByUserId(uid);

        int updated = accountMapper.deductPoints(uid, 30, acc.getVersion());
        assertThat(updated).isEqualTo(1);

        PointsAccount after = accountMapper.findByUserId(uid);
        assertThat(after.getBalance()).isEqualTo(70);
        assertThat(after.getVersion()).isEqualTo(acc.getVersion() + 1);
    }

    // ==================== SQL-01b: 乐观锁版本不匹配 -> 0行 ====================
    @Test
    @Order(2)
    void shouldFailDeductWhenVersionMismatch() {
        Long uid = 99004L;
        ensureAccount(uid, 100);
        PointsAccount acc = accountMapper.findByUserId(uid);

        int updated = accountMapper.deductPoints(uid, 10, acc.getVersion() + 999);
        assertThat(updated).isEqualTo(0);
    }

    // ==================== SQL-01c: balance 不够 -> 0行 ====================
    @Test
    @Order(3)
    void shouldFailDeductWhenBalanceInsufficient() {
        Long uid = 99005L;
        ensureAccount(uid, 10);
        PointsAccount acc = accountMapper.findByUserId(uid);

        int updated = accountMapper.deductPoints(uid, 99999, acc.getVersion());
        assertThat(updated).isEqualTo(0);
    }

    // ==================== SQL-02: addPoints 乐观锁 ====================
    @Test
    @Order(4)
    void shouldAddPointsWithOptimisticLock() {
        Long uid = 99006L;
        ensureAccount(uid, 0);
        PointsAccount acc = accountMapper.findByUserId(uid);

        int updated = accountMapper.addPoints(uid, 50, acc.getVersion());
        assertThat(updated).isEqualTo(1);

        PointsAccount after = accountMapper.findByUserId(uid);
        assertThat(after.getBalance()).isEqualTo(50);
        assertThat(after.getVersion()).isEqualTo(acc.getVersion() + 1);
    }

    // ==================== SQL-03: INSERT 新账户 ====================
    @Test
    @Order(5)
    void shouldInsertNewAccount() {
        Long uid = 99007L;
        int rows = accountMapper.insert(PointsAccount.builder()
                .userId(uid).balance(10)
                .totalRecharged(0).totalSpent(0).build());
        assertThat(rows).isEqualTo(1);
        assertThat(accountMapper.findByUserId(uid)).isNotNull();
    }

    // ==================== SQL-04: countTodayByUserAndBizType ====================
    @Test
    @Order(6)
    void shouldCountTodayTransactions() {
        Long uid = 99008L;
        ensureAccount(uid, 100);
        transactionMapper.insert(PointsTransaction.builder()
                .userId(uid).changeType("SPEND").amount(-1).balanceAfter(99)
                .bizType("ai_describe_gen").bizId("biz-count-a").build());
        transactionMapper.insert(PointsTransaction.builder()
                .userId(uid).changeType("SPEND").amount(-1).balanceAfter(98)
                .bizType("ai_describe_gen").bizId("biz-count-b").build());

        String todayStart = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toString();
        int count = transactionMapper.countTodayByUserAndBizType(uid, "ai_describe_gen", todayStart);
        assertThat(count).isEqualTo(2);
    }

    // ==================== SQL-05: existsByBizId ====================
    @Test
    @Order(7)
    void shouldFindExistingBizId() {
        Long uid = 99009L;
        ensureAccount(uid, 100);
        transactionMapper.insert(PointsTransaction.builder()
                .userId(uid).changeType("SPEND").amount(-1).balanceAfter(99)
                .bizType("ai_chat").bizId("biz-exists-1").build());

        assertThat(transactionMapper.existsByBizId("biz-exists-1", "SPEND")).isEqualTo(1);
        assertThat(transactionMapper.existsByBizId("nonexistent", "SPEND")).isEqualTo(0);
    }

    // ==================== SQL-06: updateStatusPaid ====================
    @Test
    @Order(8)
    void shouldUpdateStatusToPaid() {
        String orderNo = "IT-OP-" + System.currentTimeMillis();
        orderMapper.insert(PointsRechargeOrder.builder()
                .orderNo(orderNo).userId(99001L).planId(1L)
                .amountYuan(BigDecimal.TEN).totalPoints(100)
                .status("PAYING").msgStatus("PENDING").build());

        orderMapper.updateStatusPaid(orderNo);
        PointsRechargeOrder order = orderMapper.findByOrderNo(orderNo);
        assertThat(order.getStatus()).isEqualTo("PAID");
    }

    // ==================== SQL-07: findAllActive ====================
    @Test
    @Order(9)
    void shouldFindActivePlans() {
        List<PointsRechargePlan> plans = planMapper.findAllActive();
        assertThat(plans).isNotEmpty();
        assertThat(plans).allMatch(p -> p.getIsActive());
    }

    // ==================== SQL-08: findByRuleCode ====================
    @Test
    @Order(10)
    void shouldFindRuleByCode() {
        PointsRule rule = ruleMapper.findByRuleCode("ai_describe_gen");
        assertThat(rule).isNotNull();
        assertThat(rule.getPointsCost()).isEqualTo(1);
        assertThat(ruleMapper.findByRuleCode("nonexistent")).isNull();
    }

    // ==================== helper ====================
    private void ensureAccount(Long userId, int balance) {
        accountMapper.insert(PointsAccount.builder()
                .userId(userId).balance(balance)
                .totalRecharged(balance).totalSpent(0).build());
    }
}
