package com.sdp.app.upstream.qualification;

import com.sdp.app.upstream.qualification.UpstreamQualificationViews.QualificationMaterialFileView;
import com.sdp.app.upstream.qualification.UpstreamQualificationViews.QualificationMaterialUploadRequest;
import com.sdp.app.upstream.qualification.UpstreamQualificationViews.QualificationMineView;
import com.sdp.app.upstream.qualification.UpstreamQualificationViews.QualificationOptionsView;
import com.sdp.app.upstream.qualification.UpstreamQualificationViews.QualificationSubmitRequest;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.RequirePermission;
import com.sdp.enterprise.qualification.QualificationApplicationService;
import com.sdp.enterprise.qualification.QualificationProperties;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 上游厂家端的厂家资格认证（PG-U10）：本企业的资格、申报时的可选项、上传证明材料、提交申请
 * （契约 contracts/openapi/sdp-upstream-api.yaml）。
 *
 * <p>四个接口都只看、只动登录的人自己所在的企业：请求里没有企业标识，企业和操作人都取自登录态。
 * 权限照 PRD 01 第 3.2 节的“厂家资格认证”：上游五种角色都能看，只有企业管理员能上传、提交。
 * 同样的检查在模块的服务里还有一遍，规则、状态机、留痕、通知都在那里。
 *
 * <p>这里的接口不受资格前置的限制（{@link QualificationExempt}）：没有取得资格的企业就是靠它们来申请的。
 */
@RestController
@QualificationExempt
public class UpstreamQualificationController {

    private final QualificationApplicationService applications;
    private final QualificationProperties properties;

    public UpstreamQualificationController(QualificationApplicationService applications,
            QualificationProperties properties) {
        this.applications = applications;
        this.properties = properties;
    }

    @RequirePermission(feature = Feature.UP_QUALIFICATION, level = AccessLevel.READ)
    @GetMapping("/api/upstream/qualification")
    @Operation(operationId = "getUpstreamQualification", summary = "上游厂家端 · 本企业的厂家资格")
    public ApiResponse<QualificationMineView> getQualification() {
        return ApiResponse.ok(QualificationMineView.of(applications.mine()));
    }

    @RequirePermission(feature = Feature.UP_QUALIFICATION, level = AccessLevel.READ)
    @GetMapping("/api/upstream/qualification/options")
    @Operation(operationId = "getUpstreamQualificationOptions", summary = "上游厂家端 · 申报厂家资格时的可选项")
    public ApiResponse<QualificationOptionsView> getOptions() {
        return ApiResponse.ok(QualificationOptionsView.of(applications.options(), properties));
    }

    @RequirePermission(feature = Feature.UP_QUALIFICATION, level = AccessLevel.OPERATE)
    @PostMapping("/api/upstream/qualification/materials")
    @Operation(operationId = "uploadUpstreamQualificationMaterial", summary = "上游厂家端 · 上传一份证明材料")
    public ApiResponse<QualificationMaterialFileView> uploadMaterial(
            @Valid @RequestBody QualificationMaterialUploadRequest request) {
        return ApiResponse.ok(QualificationMaterialFileView.of(applications.upload(request.fileName(),
                request.contentType(), request.content())));
    }

    @RequirePermission(feature = Feature.UP_QUALIFICATION, level = AccessLevel.OPERATE)
    @PostMapping("/api/upstream/qualification/submit")
    @Operation(operationId = "submitUpstreamQualification", summary = "上游厂家端 · 提交厂家资格申请")
    public ApiResponse<QualificationMineView> submit(@Valid @RequestBody QualificationSubmitRequest request) {
        return ApiResponse.ok(QualificationMineView.of(applications.submit(request.toSubmission())));
    }
}
