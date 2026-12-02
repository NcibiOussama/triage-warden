package io.github.ncibioussama.triagewarden.organisation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Tells PostgreSQL which organisation each connection works for.
 *
 * Every time the application takes a connection from the pool, the current
 * organisation ({@link OrganisationContext}) is written into the setting
 * "app.organisation_id", or an empty value when there is none. A connection
 * that goes back to the pool and comes out again for another request gets
 * the value of that request: a value never leaks from one request to the
 * next.
 */
class OrganisationDataSource extends DelegatingDataSource {

	private static final String SET = "select set_config('app.organisation_id', ?, false)";

	OrganisationDataSource(DataSource target) {
		super(target);
	}

	@Override
	public Connection getConnection() throws SQLException {
		return withOrganisation(super.getConnection());
	}

	@Override
	public Connection getConnection(String username, String password) throws SQLException {
		return withOrganisation(super.getConnection(username, password));
	}

	private static Connection withOrganisation(Connection connection) throws SQLException {
		String organisation = OrganisationContext.current().map(Object::toString).orElse("");
		try (PreparedStatement statement = connection.prepareStatement(SET)) {
			statement.setString(1, organisation);
			statement.execute();
		}
		catch (SQLException ex) {
			connection.close();
			throw ex;
		}
		return connection;
	}

	@Configuration(proxyBeanMethods = false)
	static class Setup {

		/** Wraps the application's connection pool. Migrations use their own. */
		@Bean
		static BeanPostProcessor organisationDataSource() {
			return new BeanPostProcessor() {

				@Override
				public Object postProcessAfterInitialization(Object bean, String beanName) {
					if (bean instanceof DataSource dataSource && !(bean instanceof OrganisationDataSource)
							&& "dataSource".equals(beanName)) {
						return new OrganisationDataSource(dataSource);
					}
					return bean;
				}
			};
		}

		/**
		 * Refuses to start when the application's database user could skip
		 * row-level security (a superuser, or a user with BYPASSRLS): the
		 * isolation would silently be off.
		 */
		@Bean
		ApplicationRunner checkDatabaseUserCannotBypassIsolation(DataSource dataSource) {
			return (ApplicationArguments arguments) -> {
				try (Connection connection = dataSource.getConnection();
						PreparedStatement statement = connection.prepareStatement(
								"select rolsuper or rolbypassrls from pg_roles where rolname = current_user");
						ResultSet result = statement.executeQuery()) {
					if (!result.next() || result.getBoolean(1)) {
						throw new IllegalStateException("The application's database user can bypass row-level "
								+ "security. Connect with the limited user (DATABASE_APP_USER), not the owner.");
					}
				}
			};
		}
	}
}
