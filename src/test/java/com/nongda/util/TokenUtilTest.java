package com.nongda.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * TokenUtil 纯内存逻辑测试：不启动 Spring、不连数据库。
 */
class TokenUtilTest {

    @Test
    void createThenGetUserId() {
        String token = TokenUtil.create(42L);
        assertEquals(42L, TokenUtil.getUserId(token));
    }

    @Test
    void unknownTokenReturnsNull() {
        assertNull(TokenUtil.getUserId("no-such-token"));
    }

    @Test
    void blankTokenReturnsNull() {
        assertNull(TokenUtil.getUserId(null));
        assertNull(TokenUtil.getUserId("   "));
    }

    @Test
    void removeInvalidatesToken() {
        String token = TokenUtil.create(7L);
        TokenUtil.remove(token);
        assertNull(TokenUtil.getUserId(token));
    }

    @Test
    void tokensAreUnique() {
        assertNotEquals(TokenUtil.create(1L), TokenUtil.create(1L));
    }
}
