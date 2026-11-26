package com.homeolive.dao.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;

public final class ValoresJdbc {

    private ValoresJdbc() {
    }

    public static Long longNullable(ResultSet rs, String columna) throws SQLException {
        return longNullable(rs, rs.findColumn(columna));
    }

    public static Long longNullable(ResultSet rs, int columna) throws SQLException {
        long valor = rs.getLong(columna);
        return rs.wasNull() ? null : valor;
    }

    public static Integer intNullable(ResultSet rs, int columna) throws SQLException {
        int valor = rs.getInt(columna);
        return rs.wasNull() ? null : valor;
    }
}
