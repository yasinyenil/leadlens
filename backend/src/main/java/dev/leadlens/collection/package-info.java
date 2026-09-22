/**
 * Collection: source connectors (Overpass, Jobsuche, websites, CSV) and raw document storage.
 *
 * <p>See docs/02-architecture.md. Only this top-level package is the module's API; sub-packages such as
 * {@code internal} are private to the module and verified by {@code ModularityTests}.
 */
@ApplicationModule(displayName = "Collection")
package dev.leadlens.collection;

import org.springframework.modulith.ApplicationModule;
