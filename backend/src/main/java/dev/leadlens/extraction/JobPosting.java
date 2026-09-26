package dev.leadlens.extraction;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * One Jobsuche posting, read (docs/08 §3): who is hiring, and the signal that they are.
 *
 * @param employer the hiring company as an organization candidate
 * @param refnr the BA reference number, which keeps the signal unique across re-runs
 * @param title the posting's title, e.g. "Fachkraft für Lagerlogistik (m/w/d)"
 * @param occupation the BA occupation ("beruf"), when given
 * @param url the public posting on arbeitsagentur.de, for the operator to open
 * @param publishedAt when the posting was last published
 */
public record JobPosting(
        OrganizationCandidate employer,
        String refnr,
        String title,
        @Nullable String occupation,
        String url,
        Instant publishedAt) {}
