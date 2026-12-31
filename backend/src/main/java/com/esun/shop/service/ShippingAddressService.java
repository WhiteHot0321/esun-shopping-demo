package com.esun.shop.service;

import com.esun.shop.exception.BusinessException;
import com.esun.shop.repository.ShippingAddressRepository;
import com.esun.shop.repository.ShippingAddressRepository.ShippingAddress;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpStatus;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;

/**
 * Every write first locks the member row, so one member's writes run one after another and "which address is the
 * default" cannot change between reading and writing it. Different members do not wait for each other here.
 */
@Service
public class ShippingAddressService {
    /**
     * Safety net only. Moving the default re-inserts a key into uk_shipping_address_default, and InnoDB's duplicate
     * check takes gap locks there that cannot be avoided, so neighbouring members can still deadlock very rarely.
     */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @Retryable(retryFor = CannotAcquireLockException.class, maxAttempts = 3,
            backoff = @Backoff(delay = 50, multiplier = 2, maxDelay = 200, random = true))
    @interface RetryOnDeadlock {}

    private final ShippingAddressRepository repository;

    public ShippingAddressService(ShippingAddressRepository repository) {
        this.repository = repository;
    }

    public List<ShippingAddress> list(String email) {
        return repository.findAllByMemberEmail(email);
    }

    @RetryOnDeadlock
    @Transactional
    public ShippingAddress create(String email, AddressInput input) {
        lockMember(email);
        boolean makeDefault = Boolean.TRUE.equals(input.isDefault()) || !repository.hasAny(email);
        if (makeDefault) clearCurrentDefault(email);
        long id = repository.insert(email, input.label(), input.receiverName(), input.phone(),
                blankToNull(input.postalCode()), input.address(), makeDefault);
        return requireOwned(id, email);
    }

    @RetryOnDeadlock
    @Transactional
    public ShippingAddress update(long id, String email, AddressInput input) {
        lockMember(email);
        requireOwned(id, email);
        repository.update(id, email, input.label(), input.receiverName(), input.phone(),
                blankToNull(input.postalCode()), input.address());
        if (Boolean.TRUE.equals(input.isDefault())) makeDefault(id, email);
        return requireOwned(id, email);
    }

    @RetryOnDeadlock
    @Transactional
    public ShippingAddress setDefault(long id, String email) {
        lockMember(email);
        makeDefault(id, email);
        return requireOwned(id, email);
    }

    @RetryOnDeadlock
    @Transactional
    public void delete(long id, String email) {
        lockMember(email);
        ShippingAddress address = requireOwned(id, email);
        if (repository.isUsedByOrder(id)) {
            throw new BusinessException("此地址已被訂單使用，無法刪除", HttpStatus.CONFLICT);
        }
        repository.delete(id, email);
        if (address.isDefault()) {
            Long replacement = repository.firstAddressId(email);
            if (replacement != null) repository.markDefault(replacement, email);
        }
    }

    public ShippingAddress resolveForOrder(Long requestedId, String email) {
        if (requestedId != null) return requireOwned(requestedId, email);
        return repository.findDefaultByMemberEmail(email)
                .orElseThrow(() -> new BusinessException("請先新增或選擇收件地址", HttpStatus.BAD_REQUEST));
    }

    private void lockMember(String email) {
        if (repository.lockMember(email) == null) throw new BusinessException("會員不存在", HttpStatus.NOT_FOUND);
    }

    private void makeDefault(long id, String email) {
        if (requireOwned(id, email).isDefault()) return;
        clearCurrentDefault(email);
        repository.markDefault(id, email);
    }

    private void clearCurrentDefault(String email) {
        repository.findDefaultByMemberEmail(email).ifPresent(current -> repository.clearDefault(current.id()));
    }

    private ShippingAddress requireOwned(long id, String email) {
        return repository.findByIdAndMemberEmail(id, email)
                .orElseThrow(() -> new BusinessException("收件地址不存在", HttpStatus.NOT_FOUND));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    public record AddressInput(String label, String receiverName, String phone,
            String postalCode, String address, Boolean isDefault) {}
}
