package com.documentflow.shared.tenant;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Informa ao banco, em cada conexão entregue, de qual organização é o trabalho. As políticas de linha
 * (migração V11) usam essa marca, inclusive no SQL nativo, que o {@code @TenantId} não filtra.
 * <p>
 * A marca vale para a sessão do banco e é reescrita a cada entrega: uma conexão do pool nunca leva a do
 * uso anterior. Como no Hibernate, um escopo aberto com {@link TenantContext#callAs} só vale se for
 * aberto antes da transação.
 */
class TenantDataSource extends DelegatingDataSource {

    TenantDataSource(DataSource target) {
        super(target);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return marked(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return marked(super.getConnection(username, password));
    }

    private static Connection marked(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT set_config('app.organization_id', ?, false)")) {
            statement.setString(1, TenantContext.current().toString());
            statement.execute();
            return connection;
        } catch (SQLException e) {
            // sem a marca, a conexão não pode ser usada
            connection.close();
            throw e;
        }
    }
}
