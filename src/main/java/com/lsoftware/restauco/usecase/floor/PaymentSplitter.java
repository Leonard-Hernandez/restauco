package com.lsoftware.restauco.usecase.floor;

import com.lsoftware.restauco.entity.floor.exception.InvalidPaymentsException;
import com.lsoftware.restauco.entity.floor.exception.PaymentMethodNotFoundException;
import com.lsoftware.restauco.entity.floor.exception.PaymentsDoNotMatchTotalException;
import com.lsoftware.restauco.entity.floor.gateway.PaymentMethodGateway;
import com.lsoftware.restauco.entity.floor.model.Payment;
import com.lsoftware.restauco.entity.floor.model.PaymentMethod;
import com.lsoftware.restauco.usecase.floor.CloseSessionUseCase.PaymentPart;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Checks how a bill was paid (active methods, each once, adding up to the total). */
@Component
@RequiredArgsConstructor
public class PaymentSplitter {

    static final int MAX_PARTS = 5;

    private final PaymentMethodGateway paymentMethods;

    public List<Payment> split(List<PaymentPart> parts, long total) {
        if (parts == null || parts.isEmpty()) throw new InvalidPaymentsException("Choose how the bill was paid");
        if (parts.size() > MAX_PARTS) throw new InvalidPaymentsException("Use at most " + MAX_PARTS + " payment methods");

        Set<Long> seen = new HashSet<>();
        List<Payment> paid = new ArrayList<>();
        for (PaymentPart part : parts) {
            PaymentMethod method = paymentMethods.findById(part.methodId())
                    .filter(PaymentMethod::active)
                    .orElseThrow(PaymentMethodNotFoundException::new);
            if (!seen.add(method.id())) throw new InvalidPaymentsException("Each payment method can appear once");

            long amount;
            if (part.amount() == null) {
                if (parts.size() > 1) throw new InvalidPaymentsException("Give the amount paid with each method");
                amount = total;
            } else {
                amount = part.amount();
                if (amount <= 0 && total > 0) throw new InvalidPaymentsException("Each payment must be more than zero");
            }
            paid.add(new Payment(method.id(), method.name(), amount));
        }

        long sum = paid.stream().mapToLong(Payment::amount).sum();
        if (sum != total) throw new PaymentsDoNotMatchTotalException(sum, total);
        return paid;
    }
}
