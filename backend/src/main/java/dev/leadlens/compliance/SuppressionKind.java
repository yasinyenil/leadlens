package dev.leadlens.compliance;

/** What a suppression entry blocks (docs/07 {@code suppression_entry.kind}). */
public enum SuppressionKind {
    /** A whole company, by its registrable domain, e.g. {@code rheinlager.de}. */
    DOMAIN,
    EMAIL,
    /** E.164, e.g. {@code +492151555123}. */
    PHONE,
    /** A whole company, by its commercial register entry: court and number. */
    ORG_REGISTER,
    /** One person at one company: the full name and the organization id. */
    PERSON_NAME_ORG
}
