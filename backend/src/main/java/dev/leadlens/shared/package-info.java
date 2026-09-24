/**
 * Shared kernel: PoliteHttpClient, geo utilities, time, IDs and error handling. Every module may use it.
 *
 * <p>See docs/02-architecture.md. Only this top-level package is the module's API; sub-packages such as
 * {@code internal} are private to the module and verified by {@code ModularityTests}.
 */
@ApplicationModule(displayName = "Shared", type = ApplicationModule.Type.OPEN)
package dev.leadlens.shared;

import org.springframework.modulith.ApplicationModule;
