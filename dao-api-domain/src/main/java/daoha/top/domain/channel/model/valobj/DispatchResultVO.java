package daoha.top.domain.channel.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import daoha.top.domain.channel.model.entity.ChannelEntity;
/**
 * 单次调度尝试的值对象，既是路由计划中的一个候选（success 预置为 true），
 * 也承载一次真实调用的最终结果（失败时填充 errorMessage）。
 * 计划阶段由 Dispatcher 产出，执行阶段由 PlanExecutor 消费。
 *
 * @author daohaha
 */

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DispatchResultVO {
    /** 候选渠道（多 Key 池命中时由执行器做浅拷贝替换 apiKey） */
    private ChannelEntity channel;
    /** model_mapping 映射后的上游真实模型名（无映射时与请求模型一致） */
    private String upstreamModel;   // after model_mapping
    private String upstreamApiKey;  // 多 Key 池加权轮换选出的上游 Key；null 时使用渠道主 Key
    /** 本次调用是否成功：计划阶段恒为 true，执行阶段写入真实结果 */
    private boolean success;
    /** 失败原因（仅执行失败时填充） */
    private String errorMessage;
}
