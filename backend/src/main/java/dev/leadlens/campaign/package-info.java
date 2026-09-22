// package-info.java documents and annotates a whole package (≈ an assembly-level attribute, but per namespace).
/**
 * Campaigns: keyword set, keyword expansion, region, schedule and taxonomy.
 *
 * <p>See docs/02-architecture.md. Only this top-level package is the module's API; sub-packages such as
 * {@code internal} are private to the module and verified by {@code ModularityTests}.
 */
@ApplicationModule(displayName = "Campaign")
package dev.leadlens.campaign;

import org.springframework.modulith.ApplicationModule;
