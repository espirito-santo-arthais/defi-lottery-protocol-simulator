package systems.arthais.lottery.adapters.out.mock;

import systems.arthais.lottery.domain.vo.TokenAmount;
import systems.arthais.lottery.ports.out.TokenVaultPort;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public final class InMemoryTokenVaultMock implements TokenVaultPort {
    private final Map<AccountCurrencyKey, TokenAmount> balances = new HashMap<>();
    private final Map<String, TransferRecord> processedTransfers = new HashMap<>();

    @Override
    public synchronized void createAccount(String accountId, TokenAmount initialBalance) {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(initialBalance, "initialBalance");
        if (accountId.isBlank()) {
            throw new IllegalArgumentException("Account ID must not be blank");
        }
        AccountCurrencyKey key = new AccountCurrencyKey(accountId, initialBalance.tokenSymbol());
        if (balances.putIfAbsent(key, initialBalance) != null) {
            throw new IllegalArgumentException("Account already exists: " + accountId);
        }
    }

    @Override
    public synchronized TokenAmount getBalance(String accountId, String tokenSymbol) {
        TokenAmount balance = balances.get(new AccountCurrencyKey(accountId, tokenSymbol));
        if (balance == null) {
            throw new IllegalArgumentException("Unknown account or token: " + accountId + "/" + tokenSymbol);
        }
        return balance;
    }

    @Override
    public synchronized void transfer(
            String transactionId,
            String fromAccount,
            String toAccount,
            TokenAmount amount) {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(fromAccount, "fromAccount");
        Objects.requireNonNull(toAccount, "toAccount");
        Objects.requireNonNull(amount, "amount");
        if (transactionId.isBlank() || fromAccount.equals(toAccount) || amount.isZero()) {
            throw new IllegalArgumentException("Transfer details must be valid and amount must be positive");
        }

        TransferRecord transfer = new TransferRecord(fromAccount, toAccount, amount);
        TransferRecord previous = processedTransfers.get(transactionId);
        if (previous != null) {
            if (!previous.equals(transfer)) {
                throw new IllegalArgumentException("Transaction ID was reused with different transfer details");
            }
            return;
        }

        TokenAmount fromBalance = getBalance(fromAccount, amount.tokenSymbol());
        TokenAmount toBalance = getBalance(toAccount, amount.tokenSymbol());
        balances.put(new AccountCurrencyKey(fromAccount, amount.tokenSymbol()), fromBalance.subtract(amount));
        balances.put(new AccountCurrencyKey(toAccount, amount.tokenSymbol()), toBalance.add(amount));
        processedTransfers.put(transactionId, transfer);
    }

    private record AccountCurrencyKey(String accountId, String tokenSymbol) {
    }

    private record TransferRecord(String fromAccount, String toAccount, TokenAmount amount) {
    }
}