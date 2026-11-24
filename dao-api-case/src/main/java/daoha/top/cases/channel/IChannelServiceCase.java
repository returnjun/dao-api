package daoha.top.cases.channel;

import daoha.top.api.IChannelService;
import daoha.top.api.dto.*;

import java.util.List;

/**
 * 渠道管理用例接口（case 应用层）。
 * <p>
 * 继承 api 模块的 {@link IChannelService} 契约：api 层定义对外契约，
 * case 层实现业务编排。本接口不新增方法，仅作为实现类的领域内类型锚点，
 * 便于 trigger 之外的调用方依赖更窄的应用层抽象。
 *
 * @author daohaha
 */
public interface IChannelServiceCase extends IChannelService {
    // Extends IChannelService, no additional methods
}
