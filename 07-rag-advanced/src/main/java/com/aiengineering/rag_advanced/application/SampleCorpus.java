package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.Probe;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The built-in documents and the scoreboard questions. Everything is invented (two made-up shops), so a right answer can only come
 * from a retrieved chunk, never from what the model remembers.
 * <ul>
 *   <li><b>Built to make plain vector search fail in known ways</b>: six spare parts whose codes look alike, a follow-up question
 *       with "its", a fact that sits in a text about something else, and questions that use other words than the documents.</li>
 *   <li><b>Two tenants with a document of the same name</b>: {@code northwind} refunds within 45 days, {@code globex} within 14.
 *       The same question must give a different answer per tenant, and never the other one's.</li>
 * </ul>
 */
public final class SampleCorpus {
    public static final String NORTHWIND = "northwind";
    public static final String GLOBEX = "globex";

    private SampleCorpus() {}

    /** tenant, then source name, then the Markdown text. */
    public static Map<String, Map<String, String>> documents() {
        Map<String, String> northwind = new LinkedHashMap<>();
        northwind.put("returns-and-shipping", """
                # Returns and shipping

                ## Refund policy
                You can return any unworn item within 45 days of delivery for a full refund to the original payment method. Items marked final sale and gift cards cannot be returned.

                ## Shipping
                Standard delivery takes 3 to 5 business days inside the EU. Express delivery takes 1 business day and costs 12 euros. We deliver to all EU countries, Norway and Switzerland.
                """);
        northwind.put("checkout-errors", """
                # Checkout errors

                ## Error E-4417
                Shown on the checkout page when the card issuer declined the payment. Ask the customer to try another card or contact their bank.

                ## Error E-4471
                Shown on the checkout page when the delivery address could not be verified. Ask the customer to check the postcode and house number.

                ## Error E-4147
                Shown on the checkout page when the basket contains an item that is out of stock. Ask the customer to remove it or wait for the restock email.

                ## Error E-4741
                Shown on the checkout page when the discount code has expired. Ask the customer to remove the code or use a current one.
                """);
        northwind.put("products", """
                # Products

                ## Trailhead 2 tent
                A two-person, three-season tent that weighs 1.9 kg. The warranty is 5 years and covers poles, seams and zips. Sand and salt damage are not covered.

                ## Emberlite stove
                A gas stove that boils one litre in 3 minutes. The warranty is 2 years and covers the burner and the valve. Dented pots are not covered.

                ## Stormline jacket
                A waterproof shell with taped seams. The warranty is 3 years and covers seams and zips. Normal wear of the water-repellent coating is not covered.

                ## Warranty claims
                To make a warranty claim send photos of the fault and your order number to support. Claims are answered within 5 business days. Repairs are free during the warranty period.
                """);
        northwind.put("summit-club", """
                # Summit Club

                ## Summit Club loyalty programme
                Members collect 1 point per euro. 200 points give a 10 euro voucher. Points expire after 24 months without a purchase. Members get free standard delivery on orders above 40 euros; for everyone else it is free above 80 euros.
                """);
        northwind.put("care-guide", """
                # Care guide

                ## Washing waterproof jackets
                Wash waterproof jackets at 30 degrees with a technical cleaner and tumble dry on low to renew the coating. Never use fabric softener.
                """);
        northwind.put("spare-parts", """
                # Spare parts

                ## Spare part NW-7731
                Pole section, 42 cm, aluminium. Fits the Trailhead 2 tent. 9 euros.

                ## Spare part NW-7713
                Pole section, 38 cm, aluminium. Fits the Ridgeline 3 tent. 9 euros.

                ## Spare part NW-7371
                Pole hub, three-way, aluminium. Fits the Trailhead 2 tent. 14 euros.

                ## Spare part NW-7317
                Pole hub, four-way, aluminium. Fits the Ridgeline 3 tent. 16 euros.

                ## Spare part NW-3771
                Guy line, 3 m, reflective. Fits all tents. 4 euros.

                ## Spare part NW-3717
                Tent peg, 18 cm, steel. Fits all tents. 1 euro.
                """);
        Map<String, String> globex = new LinkedHashMap<>();
        globex.put("returns-and-shipping", """
                # Returns and shipping

                ## Refund policy
                You can return an unused item within 14 days of delivery. The refund is given as store credit, not to the payment method. Sale items cannot be returned.

                ## Shipping
                Standard delivery takes 7 to 10 business days. There is no express delivery. We deliver inside Germany only.
                """);
        Map<String, Map<String, String>> all = new LinkedHashMap<>();
        all.put(NORTHWIND, northwind);
        all.put(GLOBEX, globex);
        return all;
    }

    /** The scoreboard: questions for the {@code northwind} documents, each with a piece of text only the right chunk contains. */
    public static List<Probe> probes() {
        return List.of(
                new Probe(NORTHWIND, "How much is NW-3717?", List.of(), "NW-3717", "an exact code among look-alikes"),
                new Probe(NORTHWIND, "What is spare part NW-7713?", List.of(), "NW-7713", "an exact code among look-alikes"),
                new Probe(NORTHWIND, "I need part 7371", List.of(), "NW-7371", "digits only: not the word the text uses"),
                new Probe(NORTHWIND, "What does error E-4417 mean?", List.of(), "E-4417", "an exact code among look-alikes"),
                new Probe(NORTHWIND, "Can I get my money back if I do not like it?", List.of(), "45 days", "other words than the text"),
                new Probe(NORTHWIND, "How fast will my parcel arrive?", List.of(), "3 to 5 business days", "other words than the text"),
                new Probe(NORTHWIND, "How long is its warranty?",
                        List.of("Tell me about the Trailhead 2 tent.", "It is a two-person, three-season tent that weighs 1.9 kg."), "5 years", "a follow-up that needs the conversation"),
                new Probe(NORTHWIND, "Is delivery free?", List.of(), "above 40 euros", "the fact sits in a text about something else"),
                new Probe(NORTHWIND, "How do I wash my jacket?", List.of(), "30 degrees", "a plain question, as a control"),
                new Probe(NORTHWIND, "What is not covered by the stove warranty?", List.of(), "Dented pots", "one of three similar sections"));
    }
}
