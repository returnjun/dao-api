package daoha.top.domain.channel.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 路由计划值对象 —— 对齐 Rust 版 core/route_plan.rs 的设计。
 * <p>
 * 调度分为「计划生成」与「计划执行」两个阶段：
 * Dispatcher 依据渠道优先级分组、组内权重随机展开，产出一份有序候选清单；
 * 执行器按顺序逐 attempt 尝试，失败自动切换下一个候选，实现故障切换。
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RoutePlanVO {

    /** 客户端请求的原始模型名 */
    private String requestedModel;

    /** 有序候选列表（优先级从高到低，同组内按权重随机展开），每项已解析 model_mapping */
    private List<DispatchResultVO> attempts;

    public boolean isEmpty() {
        return attempts == null || attempts.isEmpty();
    }
}
