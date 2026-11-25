-- 카드 담당자 변경 기록: 활동 기록에 누가(팀 키면 비움), 이전 담당자 → 새 담당자를 남긴다
alter table card_activity
    alter column member_id drop not null,
    alter column file_path drop not null,
    add column from_member_id uuid,
    add column to_member_id   uuid;
