package org.sjtu.se.bookstore.transaction;
/** Deliberately thrown after INSERT to prove cross-database automatic rollback. */
public class SimulatedOrderFailureException extends RuntimeException {
    public SimulatedOrderFailureException() { super("模拟订单入库异常，已触发 Seata 全局回滚"); }
}
