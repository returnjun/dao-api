package daoha.top.domain.channel.service;

import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.DispatchResultVO;
import daoha.top.domain.channel.model.valobj.RoutePlanVO;

import java.util.List;

/**
 * 渠道调度器端口 —— 负责把「选渠道」从「发起调用」中拆出来：
 * 这里只产出候选顺序（计划），真正执行与故障切换由网关侧 PlanExecutor 完成。
 *
 * @author daohaha
 */
public interface IDispatcher {

    /** 列出密钥能够路由到的模型名，包含允许访问的模型别名。 */
    List<String> listModels(ApiKeyEntity apiKey);

    /**
     * 选择单个渠道（兼容旧调用方），等价于取路由计划的第一个候选。
     */
    DispatchResultVO dispatch(String model);

    /**
     * 生成路由计划：按优先级分组（高优先级在前），组内按权重随机展开。
     * 对齐 Rust 版 core/route_plan.rs 的「计划与执行分离」设计。
     *
     * @param model           客户端请求的模型名
     * @param allowedChannels API Key 允许使用的渠道 ID 白名单；null 或空表示不限制
     */
    RoutePlanVO planRoute(String model, List<String> allowedChannels);

    /** 管理台诊断只生成选定渠道的单项计划。 */
    RoutePlanVO planChannelTest(ChannelEntity channel, String model);
}
