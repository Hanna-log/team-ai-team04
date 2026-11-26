package dev.teamai.intellij;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import dev.teamai.intellij.core.Texts;

/** IntelliJ 안에서: 키가 없는 프로젝트에서는 확장이 조용히 쉰다(띠 없음, 상태 표시줄 없음). */
public class TeamAiPlatformTest extends BasePlatformTestCase {

	public void testQuietWithoutKey() {
		TeamAiService service = TeamAiService.of(getProject());
		service.start();
		assertFalse(service.enabled());
		assertEquals(Texts.DISCONNECTED, service.statusText());
		assertNull(service.workingNowPage());
		assertFalse(new TeamAiStatusWidgetFactory().isAvailable(getProject()));
		var file = myFixture.configureByText("A.java", "class A {}").getVirtualFile();
		assertNull(new TeamAiBannerProvider().collectNotificationData(getProject(), file));
	}

}
