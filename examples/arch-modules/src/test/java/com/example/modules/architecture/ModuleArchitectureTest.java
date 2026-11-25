package com.example.modules.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/** team-ai가 공용 규칙(기능별 모듈)으로 만든 검사예요. 모듈 경계와 모듈 간 순환을 막아요. */
class ModuleArchitectureTest {

	private static final JavaClasses CLASSES = new ClassFileImporter()
		.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
		.importPackages("com.example.modules");

	@Test
	void verifiesSpringModulithBoundaries() {
		ApplicationModules.of("com.example.modules").verify();
	}

	@Test
	void modulesAreFreeOfCycles() {
		slices().matching("com.example.modules.(*)..").should().beFreeOfCycles().allowEmptyShould(true).check(CLASSES);
	}

}
