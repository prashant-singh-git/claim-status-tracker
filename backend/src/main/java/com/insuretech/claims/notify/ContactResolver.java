package com.insuretech.claims.notify;

import com.insuretech.claims.claims.Customer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Decides which channels may be used for a customer: opted in AND holding a syntactically valid address. */
@Component
public class ContactResolver {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PHONE = Pattern.compile("^\\+\\d{8,15}$");

    public record ChannelTarget(Channel channel, String recipient) {
    }

    public List<ChannelTarget> channelsFor(Customer customer) {
        List<ChannelTarget> targets = new ArrayList<>();
        String email = customer.getEmail() == null ? "" : customer.getEmail().trim();
        if (customer.isEmailOptIn() && EMAIL.matcher(email).matches()) {
            targets.add(new ChannelTarget(Channel.EMAIL, email));
        }
        String phone = customer.getPhone() == null ? "" : customer.getPhone().trim();
        if (customer.isSmsOptIn() && PHONE.matcher(phone).matches()) {
            targets.add(new ChannelTarget(Channel.SMS, phone));
        }
        return targets;
    }
}
