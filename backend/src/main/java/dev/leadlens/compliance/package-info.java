/**
 * Compliance: suppression list, retention jobs, subject requests and audit.
 *
 * <p>See docs/02-architecture.md. Only this top-level package is the module's API; sub-packages such as
 * {@code internal} are private to the module and verified by {@code ModularityTests}.
 */
@ApplicationModule(displayName = "Compliance")
package dev.leadlens.compliance;

import org.springframework.modulith.ApplicationModule;
