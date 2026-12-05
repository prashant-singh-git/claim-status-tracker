package com.insuretech.claims.notify;

import static org.assertj.core.api.Assertions.assertThat;

import com.insuretech.claims.claims.Customer;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContactResolverTest {

    ContactResolver resolver = new ContactResolver();

    static Customer customer(String email, String phone, boolean emailOptIn, boolean smsOptIn) {
        Customer c = new Customer();
        c.setName("X");
        c.setEmail(email);
        c.setPhone(phone);
        c.setEmailOptIn(emailOptIn);
        c.setSmsOptIn(smsOptIn);
        return c;
    }

    @Test
    void emailAndSmsOptIn_givesBothChannels() {
        List<ContactResolver.ChannelTarget> t =
                resolver.channelsFor(customer("priya.n@example.com", "+15550000001", true, true));
        assertThat(t).extracting(ContactResolver.ChannelTarget::channel)
                .containsExactly(Channel.EMAIL, Channel.SMS);
        assertThat(t).extracting(ContactResolver.ChannelTarget::recipient)
                .containsExactly("priya.n@example.com", "+15550000001");
    }

    @Test
    void emailOnly_givesEmail() {
        assertThat(resolver.channelsFor(customer("marcus.t@example.com", null, true, false)))
                .extracting(ContactResolver.ChannelTarget::channel).containsExactly(Channel.EMAIL);
    }

    @Test
    void noContactDetails_givesNothing() {
        assertThat(resolver.channelsFor(customer(null, null, false, false))).isEmpty();
    }

    @Test
    void emailOptInButMalformedEmail_isNoContact() {
        assertThat(resolver.channelsFor(customer("not-an-email", null, true, false))).isEmpty();
        assertThat(resolver.channelsFor(customer("   ", null, true, false))).isEmpty();
    }

    @Test
    void validEmailButNotOptedIn_isSkipped() {
        assertThat(resolver.channelsFor(customer("a@example.com", null, false, false))).isEmpty();
    }

    @Test
    void smsOptInWithoutPhone_isSkipped() {
        assertThat(resolver.channelsFor(customer(null, null, false, true))).isEmpty();
        assertThat(resolver.channelsFor(customer(null, "", false, true))).isEmpty();
    }

    @Test
    void smsOptInWithMalformedPhone_isSkipped() {
        assertThat(resolver.channelsFor(customer(null, "12345", false, true))).isEmpty();
        assertThat(resolver.channelsFor(customer(null, "0044 20 1234", false, true))).isEmpty();
    }
}
