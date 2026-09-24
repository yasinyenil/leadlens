/**
 * Connector SPI of the {@code collection} module: the contract a data source implements (docs/08).
 *
 * <p>Published as the named interface {@code spi} (ADR-0012), so other modules can trigger a run without seeing how
 * any connector works.
 */
@NamedInterface("spi")
package dev.leadlens.collection.spi;

import org.springframework.modulith.NamedInterface;
