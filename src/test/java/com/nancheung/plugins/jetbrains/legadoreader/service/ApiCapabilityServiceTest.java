package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.nancheung.plugins.jetbrains.legadoreader.api.ApiException;
import org.junit.Test;

import java.net.ConnectException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 服务能力降级单元测试
 * 验证只有「接口不存在」才触发降级，临时故障不影响能力判定
 *
 * @author NanCheung
 */
public class ApiCapabilityServiceTest {

    @Test
    public void featuresAreAvailableByDefault() {
        ApiCapabilityService service = new ApiCapabilityService();

        assertTrue(service.isAvailable(ApiCapabilityService.Feature.COVER));
        assertTrue(service.isAvailable(ApiCapabilityService.Feature.WRITE));
        assertTrue(service.isAvailable(ApiCapabilityService.Feature.SEARCH));
    }

    @Test
    public void unsupportedEndpointDisablesFeature() {
        ApiCapabilityService service = new ApiCapabilityService();

        service.reportFailure(ApiCapabilityService.Feature.COVER,
                new ApiException(ApiException.Reason.UNSUPPORTED, "http://host/cover", null, 404, null));

        assertFalse(service.isAvailable(ApiCapabilityService.Feature.COVER));
        assertTrue("其他功能不受影响", service.isAvailable(ApiCapabilityService.Feature.WRITE));
    }

    @Test
    public void transientFailureKeepsFeatureAvailable() {
        ApiCapabilityService service = new ApiCapabilityService();

        service.reportFailure(ApiCapabilityService.Feature.WRITE,
                new ApiException(ApiException.Reason.CONNECT_FAILED, "http://host/saveBook", null,
                        new ConnectException("connection refused")));

        assertTrue("网络抖动不应永久关闭功能", service.isAvailable(ApiCapabilityService.Feature.WRITE));
    }

    @Test
    public void nestedUnsupportedCauseIsDetected() {
        ApiCapabilityService service = new ApiCapabilityService();

        RuntimeException wrapper = new RuntimeException("调用失败",
                new ApiException(ApiException.Reason.UNSUPPORTED, "http://host/image", null, 501, null));

        service.reportFailure(ApiCapabilityService.Feature.IMAGE, wrapper);

        assertFalse(service.isAvailable(ApiCapabilityService.Feature.IMAGE));
    }

    @Test
    public void successRestoresFeature() {
        ApiCapabilityService service = new ApiCapabilityService();

        service.reportFailure(ApiCapabilityService.Feature.SEARCH,
                new ApiException(ApiException.Reason.UNSUPPORTED, "ws://host/searchBook", null, null));
        assertFalse(service.isAvailable(ApiCapabilityService.Feature.SEARCH));

        // 服务端升级后无需重启 IDE
        service.reportSuccess(ApiCapabilityService.Feature.SEARCH);
        assertTrue(service.isAvailable(ApiCapabilityService.Feature.SEARCH));
    }

    @Test
    public void resetClearsAllVerdicts() {
        ApiCapabilityService service = new ApiCapabilityService();

        service.reportFailure(ApiCapabilityService.Feature.REPLACE_RULE,
                new ApiException(ApiException.Reason.UNSUPPORTED, "http://host/getReplaceRules", null, 404, null));
        service.reset();

        assertTrue("切换服务端后应重新判定", service.isAvailable(ApiCapabilityService.Feature.REPLACE_RULE));
    }
}
