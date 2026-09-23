/**
 * Scoring: fit and intent score per campaign.
 *
 * <p>See docs/02-architecture.md. Only this top-level package is the module's API; sub-packages such as
 * {@code internal} are private to the module and verified by {@code ModularityTests}.
 */
@ApplicationModule(displayName = "Scoring")
package dev.leadlens.scoring;

import org.springframework.modulith.ApplicationModule;
