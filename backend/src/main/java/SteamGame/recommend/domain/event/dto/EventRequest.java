package SteamGame.recommend.domain.event.dto;

import SteamGame.recommend.domain.event.entity.FunnelEventType;
import SteamGame.recommend.domain.event.entity.ShareChannel;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record EventRequest(
        @NotNull FunnelEventType type,
        @Size(max = 32) String ref,
        ShareChannel channel,
        @Pattern(regexp = "^[A-Za-z0-9_-]{1,64}$") String clientId,
        // 첫 방문의 유입원, LANDING_VISIT 에만 허용한다, 정해진 글자만 받아 자유 문장이 저장되지 않게 함
        @Pattern(regexp = "^[a-z0-9._-]{1,32}$") String source,
        @Pattern(regexp = "^[A-Za-z0-9._-]{1,64}$") String campaign,
        @Pattern(regexp = "^/[A-Za-z0-9/._-]{0,63}$") String landing) {

    // 유입원이 없던 예전 요청 모양
    public EventRequest(FunnelEventType type, String ref, ShareChannel channel, String clientId) {
        this(type, ref, channel, clientId, null, null, null);
    }

    public boolean hasInflow() {
        return source != null || campaign != null || landing != null;
    }
}
