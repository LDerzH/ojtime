package com.ojtime.web.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** {@link ApiResult} 统一响应体测试。 */
class ApiResultTest {

    @Test
    void ok载荷带默认码与消息() {
        ApiResult<String> r = ApiResult.ok("hi");
        assertEquals(0, r.getCode());
        assertEquals("ok", r.getMessage());
        assertEquals("hi", r.getData());
    }

    @Test
    void error无载荷() {
        ApiResult<Void> r = ApiResult.error(404, "not found");
        assertEquals(404, r.getCode());
        assertEquals("not found", r.getMessage());
        assertNull(r.getData());
    }

    @Test
    void 构造器与setter正常工作() {
        ApiResult<Integer> r = new ApiResult<>(1, "m", 5);
        assertEquals(1, r.getCode());
        assertEquals("m", r.getMessage());
        assertEquals(5, r.getData());
        r.setCode(2);
        r.setMessage("n");
        r.setData(6);
        assertEquals(2, r.getCode());
        assertEquals("n", r.getMessage());
        assertEquals(6, r.getData());
    }

    @Test
    void 无参构造器可用() {
        ApiResult<String> r = new ApiResult<>();
        assertEquals(0, r.getCode());
        assertNull(r.getMessage());
        assertNull(r.getData());
    }
}
