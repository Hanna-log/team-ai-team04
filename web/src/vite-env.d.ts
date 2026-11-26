/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 팀원 설정 명령에 넣을 서버 주소. 없으면 지금 접속한 주소(개발 :5173이면 :8080). */
  readonly VITE_TEAMAI_SERVER_URL?: string;
}
