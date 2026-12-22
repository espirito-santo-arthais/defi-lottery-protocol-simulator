package systems.arthais.lottery.ports.out;

import systems.arthais.lottery.domain.vo.TokenAmount;

public interface TokenVaultPort {
    void createAccount(String accountId, TokenAmount initialBalance);

    TokenAmount getBalance(String accountId, String tokenSymbol);

    void transfer(String transactionId, String fromAccount, String toAccount, TokenAmount amount);
}