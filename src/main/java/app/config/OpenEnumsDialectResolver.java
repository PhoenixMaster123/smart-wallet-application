package app.config;

import org.hibernate.dialect.Dialect;
import org.hibernate.dialect.H2Dialect;
import org.hibernate.dialect.MySQLDialect;
import org.hibernate.engine.jdbc.dialect.spi.DialectResolutionInfo;
import org.hibernate.engine.jdbc.dialect.spi.DialectResolver;

/**
 * Leaves it to the application which constants an enum has.
 *
 * <p>For an enum that is stored as text Hibernate has the database check the column, against the
 * constants there are when it creates that column. {@code ddl-auto=update} adds columns to existing
 * tables but never changes a check, so after an update they would refuse every new constant.
 */
public class OpenEnumsDialectResolver implements DialectResolver {

    @Override
    public Dialect resolveDialect(DialectResolutionInfo info) {
        return switch (info.getDatabaseName()) {
            case "MySQL" -> new MySQLDialect(info) {
                @Override
                public boolean supportsColumnCheck() {
                    return false;
                }
            };
            // The database of the tests
            case "H2" -> new H2Dialect(info) {
                @Override
                public boolean supportsColumnCheck() {
                    return false;
                }
            };
            // Hibernate finds the others by itself
            default -> null;
        };
    }
}
