package daoha.top.domain.channel.model.valobj;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/** 每个渠道独立持久化。所有时间均为 Unix 毫秒，不保存上游响应或凭据。 */
@Data
public class ModelSyncState {
    private long attemptedAt;
    private long lastCompleteAt;
    private boolean success;
    private String message;
    private int added;
    private int removed;
    private int total;
    private Map<String, Long> missingSince = new LinkedHashMap<>();
}
