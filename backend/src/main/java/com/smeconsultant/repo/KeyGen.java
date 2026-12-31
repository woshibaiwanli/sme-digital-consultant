package com.smeconsultant.repo;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

/**
 * INSERT 返回自增主键（MySQL / H2 通用的 GeneratedKeyHolder 方式）。
 * 参数用 MapSqlParameterSource（支持 null 值；java.util.Map.of 不允许 null）。
 */
public final class KeyGen {

    private KeyGen() {}

    public static long insert(NamedParameterJdbcTemplate np, String sql, MapSqlParameterSource params) {
        KeyHolder kh = new GeneratedKeyHolder();
        np.update(sql, params, kh, new String[]{"id"});
        Number key = kh.getKey();
        if (key == null) {
            throw new IllegalStateException("INSERT 未返回自增主键");
        }
        return key.longValue();
    }
}
