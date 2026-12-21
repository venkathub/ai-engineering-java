package com.aiengineering.tool_calling.domain.port;

import java.math.BigDecimal;

/** <b>Port</b>: an outside service a tool depends on. It can be slow or down, so the caller sets a time limit and expects failure. */
public interface Carrier {
    /** The price in euros to send a parcel. Throws when the carrier does not deliver there or is not reachable. */
    BigDecimal quote(String country, double kilograms);
}
