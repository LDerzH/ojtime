package com.ojtime.web.ai.provider;

/**
 * AI 生成提供方抽象（方案 v2 §11「定义 AiProvider 接口」）。
 *
 * <p><b>命名说明</b>：本接口名为 {@code AiProvider}（与方案口径一致），位于
 * {@code com.ojtime.web.ai.provider} 包；既有「大模型配置项」DTO
 * {@code com.ojtime.web.ai.dto.AiProvider} 同名不同包，引用时用全限定名区分。</p>
 *
 * <p><b>实现选择</b>：由 Spring Boot 条件装配决定注入哪一个：</p>
 * <ul>
 *   <li>{@code ojtime.ai.provider=openai-compatible}（缺省，{@code matchIfMissing=true}）
 *       → {@link OpenAiCompatibleAiProvider}（OpenAI 兼容网关，走站上已有 {@code ai.providers} 配置）；</li>
 *   <li>{@code ojtime.ai.provider=fallback} → {@link FallbackAiProvider}（永远降级）。</li>
 * </ul>
 *
 * <p><b>铁律</b>：本接口只负责「把一段提示变成一段文本」，<b>绝不抛出到主流程</b>——
 * 上层 {@code AiGenerationService} 负责把不可用 / 异常统一收敛成降级文本。</p>
 */
public interface AiProvider {

    /** 实现类别名（供状态展示：{@code openai-compatible} / {@code fallback}）。 */
    String kind();

    /** 当前是否具备可用的大模型配置（未配置 → false，上层据此走降级模板）。 */
    boolean available();

    /**
     * 生成一次文本。
     *
     * @param taskType     任务类型（HINT_DRAFT / STUDENT_REPORT ...），用于任务级路由
     * @param systemPrompt system 提示
     * @param userPrompt   user 提示
     * @return 生成结果（含实际应答的 provider / model 名）
     * @throws AiProviderException 全部候选模型均失败
     */
    AiGeneration generate(String taskType, String systemPrompt, String userPrompt);
}
