package uz.osoncode.zeebeorch.orchestrator.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uz.osoncode.zeebeorch.ledger.store.DispatchLedger;
import uz.osoncode.zeebeorch.ledger.store.EffectStore;
import uz.osoncode.zeebeorch.ledger.store.OutboxStore;
import uz.osoncode.zeebeorch.ledger.store.RecoveryStore;
import uz.osoncode.zeebeorch.ledger.store.SettleStore;

/** The ledger's stores as beans. */
@Configuration
public class LedgerConfig {

    @Bean
    TransactionTemplate transactionTemplate(PlatformTransactionManager transactionManager) {
        return new TransactionTemplate(transactionManager);
    }

    @Bean
    DispatchLedger dispatchLedger(JdbcClient jdbc, TransactionTemplate transactions) {
        return new DispatchLedger(jdbc, transactions);
    }

    @Bean
    OutboxStore outboxStore(JdbcClient jdbc, TransactionTemplate transactions) {
        return new OutboxStore(jdbc, transactions);
    }

    @Bean
    SettleStore settleStore(JdbcClient jdbc, TransactionTemplate transactions) {
        return new SettleStore(jdbc, transactions);
    }

    @Bean
    RecoveryStore recoveryStore(JdbcClient jdbc, TransactionTemplate transactions) {
        return new RecoveryStore(jdbc, transactions);
    }

    @Bean
    EffectStore effectStore(JdbcClient jdbc, TransactionTemplate transactions, RecoveryStore recovery) {
        return new EffectStore(jdbc, transactions, recovery);
    }
}
