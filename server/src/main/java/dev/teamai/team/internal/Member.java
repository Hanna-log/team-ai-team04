package dev.teamai.team.internal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "member")
public class Member {

	@Id
	private UUID id;

	@Column(name = "team_id", nullable = false)
	private UUID teamId;

	@Column(nullable = false)
	private String name;

	@Column(nullable = false)
	private String agent;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	/** 화면에 보여 주는 순서. 없으면 등록한 순서대로 뒤에 온다. */
	@Column(name = "display_order")
	private Integer displayOrder;

	/** 디스코드 알림에서 @로 부를 사용자 아이디(숫자). 없으면 이름만 쓴다. */
	@Column(name = "discord_user_id")
	private String discordUserId;

	/** 내보낸 때. 없으면 지금 팀원이다. */
	@Column(name = "removed_at")
	private Instant removedAt;

	/** 마지막으로 보낸 키트 버전. {@link #kitSeenAt}만 있고 이 값이 없으면 버전을 싣지 않는 옛 키트다. */
	@Column(name = "kit_version")
	private String kitVersion;

	@Column(name = "kit_seen_at")
	private Instant kitSeenAt;

	/** 훅이 마지막으로 알려 준 원문 공유 상태. 아직 모르면 {@code null}. */
	@Column(name = "share_prompts")
	private Boolean sharePrompts;

	/** 웹 내 설정에서 고른 AI별 작업 모델. {@code null}이면 팀원 기본값을 따른다. */
	@Column(name = "claude_model")
	private String claudeModel;

	@Column(name = "codex_model")
	private String codexModel;

	@Column(name = "agy_model")
	private String agyModel;

	/** 웹 내 설정에서 고른 노력치(Claude Code effortLevel, Codex model_reasoning_effort). */
	@Column(name = "claude_effort")
	private String claudeEffort;

	@Column(name = "codex_effort")
	private String codexEffort;

	/** 요약 횟수(every·reduced). {@code null}이면 every. */
	@Column(name = "summary_frequency")
	private String summaryFrequency;

	/** 활동 시각 공개 단위(minute·30m·1h·2h·3h). {@code null}이면 minute. */
	@Column(name = "activity_unit")
	private String activityUnit;

	/** 내 GitHub 아이디. 계획판에서 "내 담당 이슈 모두 가져오기"가 GitHub 담당자로 이 아이디를 찾는다. {@code null}이면 미등록. */
	@Column(name = "github_login")
	private String githubLogin;

	protected Member() {
	}

	public String getClaudeModel() {
		return claudeModel;
	}

	public String getCodexModel() {
		return codexModel;
	}

	public String getAgyModel() {
		return agyModel;
	}

	public String getClaudeEffort() {
		return claudeEffort;
	}

	public String getCodexEffort() {
		return codexEffort;
	}

	public void changeModels(String claudeModel, String claudeEffort, String codexModel, String codexEffort,
			String agyModel) {
		this.claudeModel = claudeModel;
		this.claudeEffort = claudeEffort;
		this.codexModel = codexModel;
		this.codexEffort = codexEffort;
		this.agyModel = agyModel;
	}

	public String getSummaryFrequency() {
		return summaryFrequency;
	}

	public void changeSummaryFrequency(String summaryFrequency) {
		this.summaryFrequency = summaryFrequency;
	}

	public String getActivityUnit() {
		return activityUnit;
	}

	public void changeActivityUnit(String activityUnit) {
		this.activityUnit = activityUnit;
	}

	public String getGithubLogin() {
		return githubLogin;
	}

	public void changeGithubLogin(String githubLogin) {
		this.githubLogin = githubLogin;
	}

	public String getKitVersion() {
		return kitVersion;
	}

	public Instant getKitSeenAt() {
		return kitSeenAt;
	}

	public Boolean getSharePrompts() {
		return sharePrompts;
	}

	public void seeKit(String version, Instant now) {
		this.kitVersion = version;
		this.kitSeenAt = now;
	}

	public void changeSharePrompts(boolean sharePrompts) {
		this.sharePrompts = sharePrompts;
	}

	public Instant getRemovedAt() {
		return removedAt;
	}

	/** 내보낸다: 디스코드 아이디를 지우고 나간 때를 남긴다. 이미 나갔으면 그대로 둔다. */
	public void remove(Instant now) {
		if (removedAt == null) {
			removedAt = now;
		}
		discordUserId = null;
	}

	public String getDiscordUserId() {
		return discordUserId;
	}

	public void changeDiscordUserId(String discordUserId) {
		this.discordUserId = discordUserId;
	}

	public Member(UUID teamId, String name, String agent, Instant createdAt) {
		this.id = UUID.randomUUID();
		this.teamId = teamId;
		this.name = name;
		this.agent = agent;
		this.createdAt = createdAt;
	}

	public UUID getId() {
		return id;
	}

	public UUID getTeamId() {
		return teamId;
	}

	public String getName() {
		return name;
	}

	public String getAgent() {
		return agent;
	}

	/** 쓰는 AI 에이전트를 바꾼다({@code none} = AI 안 씀). 지난 세션 기록의 에이전트는 그대로다. */
	public void changeAgent(String agent) {
		this.agent = agent;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

}
