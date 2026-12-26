package com.neelastack.wellness;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/admin/orders")
class PaymentReview {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Razorpay provider;
    private final PaymentController ledger;
    private final boolean refunds, automatic;

    PaymentReview(JdbcTemplate db,TransactionTemplate tx,Razorpay provider,PaymentController ledger,
                  @Value("${REFUNDS_ENABLED:false}") boolean refunds,
                  @Value("${RECONCILE_ENABLED:false}") boolean automatic) {
        this.db=db;
        this.tx=tx;
        this.provider=provider;
        this.ledger=ledger;
        this.refunds=refunds;
        this.automatic=automatic;
    }

    record Refund(@Min(100) int amount,@PositiveOrZero int expectedRefunded,
                  @NotBlank @Size(max=180) String reason,@NotNull UUID requestId) {}

    @PostMapping("/{order}/refund")
    @ResponseStatus(NO_CONTENT)
    void submit(@PathVariable String order,@Valid @RequestBody Refund input) {
        if (!refunds || !provider.enabled()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        // A read-only refresh catches dashboard refunds before reserving local funds.
        if (check(order)) throw new ResponseStatusException(CONFLICT);
        String receipt=input.requestId().toString();
        String payment=tx.execute(status -> {
            db.queryForList("SELECT order_id FROM payment_order WHERE order_id=? FOR UPDATE",order);
            if(Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM reservation r JOIN practice p ON p.id=r.practice_id
                WHERE r.credit=? AND r.state='booked' AND NOT p.cancelled AND p.starts+p.minutes*interval '1 minute'>now())
                """,Boolean.class,order))) throw new ResponseStatusException(CONFLICT);
            var ids=db.queryForList("""
                INSERT INTO refund_request(receipt,order_id,payment_id,amount,reason,state)
                SELECT ?,order_id,payment_id,?,?,'unknown' FROM purchase_summary
                WHERE order_id=? AND status='paid' AND refunded=? AND amount-refunded>=?
                ON CONFLICT DO NOTHING RETURNING payment_id
                """,String.class,receipt,input.amount(),input.reason().strip(),order,input.expectedRefunded(),input.amount());
            if(ids.isEmpty()) throw new ResponseStatusException(CONFLICT);
            return ids.getFirst();
        });
        // Committed before network I/O. A timeout leaves a visible hold. Never replay a POST on a timer.
        JsonNode result=provider.refund(payment,input.amount(),receipt);
        if (!payment.equals(result.path("payment_id").asString("")) ||
                result.path("amount").asInt(0)!=input.amount() || !receipt.equals(result.path("receipt").asString("")))
            throw new ResponseStatusException(BAD_GATEWAY);
        ledger.recordRefund(result);
    }

    @PostMapping("/{order}/check")
    @ResponseStatus(NO_CONTENT)
    void refresh(@PathVariable String order) { check(order); }

    boolean retryable(String order){
        if(!provider.enabled())return false;
        var items=provider.paymentsFor(order).path("items");
        if(!items.isArray() || items.size()>=10)return false;
        for(JsonNode item:items){
            if(!"failed".equals(item.path("status").asString(""))){
                if("captured".equals(item.path("status").asString("")))check(order);
                return false;
            }
        }
        return true;
    }

    private boolean check(String order) {
        if(!provider.enabled()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        if(!order.matches("order_[a-zA-Z0-9]{1,30}")) throw new ResponseStatusException(BAD_REQUEST);
        var rows=db.queryForList("SELECT amount,payment_id FROM payment_order WHERE order_id=?",order);
        if(rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        int amount=(int)rows.getFirst().get("amount");
        String payment=(String)rows.getFirst().get("payment_id");
        boolean pending=false;
        try {
            if(payment==null) {
                var items=provider.paymentsFor(order).path("items");
                if(!items.isArray()) throw new ResponseStatusException(BAD_GATEWAY);
                for(JsonNode p:items) {
                    String id=p.path("id").asString("");
                    if("captured".equals(p.path("status").asString("")) || "refunded".equals(p.path("status").asString(""))) {
                        boolean reversed="refunded".equals(p.path("status").asString("")) && p.path("captured").asBoolean(false)
                            && order.equals(p.path("order_id").asString("")) && id.matches("pay_[A-Za-z0-9]{1,30}")
                            && amount==p.path("amount").asInt(0) && "INR".equals(p.path("currency").asString(""));
                        if(payment!=null || !(reversed || PaymentController.captured(p,order,id,amount)))
                            throw new ResponseStatusException(BAD_GATEWAY);
                        payment=id;
                        pending=reversed;
                    }
                }
            }
            if(payment!=null) {
                boolean reversed=pending;
                pending=syncRefunds(payment);
                if(reversed && db.queryForObject("SELECT coalesce(sum(amount),0) FROM settled_refund WHERE payment_id=?",Long.class,payment)<amount)
                    throw new ResponseStatusException(BAD_GATEWAY);
                ledger.markPaid(order,payment,amount);
            }
            db.update("UPDATE payment_order SET checked_at=now(),check_failed=false WHERE order_id=?",order);
            return pending;
        } catch(RuntimeException ex) {
            db.update("UPDATE payment_order SET checked_at=now(),check_failed=true WHERE order_id=?",order);
            throw ex;
        }
    }

    private boolean syncRefunds(String payment) {
        boolean pending=false;
        for(int offset=0;offset<1000;offset+=100) {
            var items=provider.refundsFor(payment,offset).path("items");
            if(!items.isArray()) throw new ResponseStatusException(BAD_GATEWAY);
            for(JsonNode item:items) {
                if(!payment.equals(item.path("payment_id").asString(""))) throw new ResponseStatusException(BAD_GATEWAY);
                ledger.recordRefund(item);
                pending|="pending".equals(item.path("status").asString(""));
            }
            if(items.size()<100) return pending;
        }
        throw new ResponseStatusException(BAD_GATEWAY);
    }

    @Scheduled(fixedDelay=300000,initialDelay=60000)
    void sweep() {
        if(!automatic || !provider.enabled()) return;
        for(String id:db.queryForList("""
            SELECT order_id FROM payment_order p WHERE
              (status='pending' AND created_at>now()-interval '7 days') OR
              (status='paid' AND paid_at>now()-interval '90 days') OR
              EXISTS (SELECT 1 FROM refund_request r WHERE r.order_id=p.order_id AND r.state IN ('unknown','pending'))
            ORDER BY checked_at NULLS FIRST,created_at LIMIT 12
            """,String.class)) {
            try { check(id); }
            catch(RuntimeException ex) {
                // Surface failed checks in the studio and leave other orders eligible.
                db.update("UPDATE payment_order SET checked_at=now(),check_failed=true WHERE order_id=?",id);
            }
        }
    }
}
