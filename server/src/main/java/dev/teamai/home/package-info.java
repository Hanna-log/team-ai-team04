/**
 * 홈(오늘) 화면: 지금 작업 중·겹침·나에게 온 것·내 카드·팀 기록을 한 번에 모아 준다. 새로 계산하는 기록은 없고 board·session·rules가
 * 이미 주는 것을 묶는다. 저장하는 것은 '나에게 온 것'을 처리한 표시뿐이다.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Home",
		allowedDependencies = { "common", "team", "session", "board", "rules" })
package dev.teamai.home;
