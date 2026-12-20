package com.aiengineering.rag_basics.application;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Three small made-up documents of a made-up shop, so the page has something to ask about on first open. The facts are invented on
 * purpose (a 45-day refund window, an order code format): the model cannot know them from training, so a right answer can only have
 * come from the retrieved chunk.
 */
public final class SampleCorpus {
    private SampleCorpus() {}

    public static Map<String, String> documents() {
        Map<String, String> docs = new LinkedHashMap<>();
        docs.put("refund-policy", """
                Refund policy of Northwind Outfitters.

                You can return any unworn item within 45 days of delivery for a full refund. The refund is paid to the original payment method within 7 business days after the return arrives at our warehouse.

                Sale items marked "final sale" cannot be returned. Gift cards cannot be refunded.

                To start a return, open the order in your account and choose "Return items". A prepaid return label is sent by email. Return shipping is free inside the country and costs 9 euros from abroad.

                If an item arrives damaged, send a photo to help@northwind.example within 14 days and we replace it without asking for the damaged item back.
                """);
        docs.put("shipping", """
                Shipping at Northwind Outfitters.

                Standard shipping takes 3 to 5 business days and is free for orders above 60 euros. Below that it costs 4.90 euros.

                Express shipping takes 1 business day when the order is placed before 14:00 and costs 12 euros.

                Every order gets a tracking code that starts with NW followed by eight digits, for example NW20417733. The code is in the shipping confirmation email.

                We ship to all EU countries. We do not ship to post office boxes.
                """);
        docs.put("account-help", """
                Account help for Northwind Outfitters.

                To reset your password, choose "Forgot password" on the sign-in page. The reset link is valid for 30 minutes.

                You can change your email address under Account, then Profile. The change must be confirmed from the old address.

                Deleting an account removes saved addresses and the order history after 30 days. Invoices are kept for 10 years because the law requires it.

                Support is open Monday to Friday from 9:00 to 17:00 and answers email within one business day.
                """);
        return docs;
    }
}
