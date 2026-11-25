package com.example.layered.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/** team-ai가 공용 규칙(계층형)으로 만든 검사예요. controller → service → repository 방향만 허용해요. */
class LayeredArchitectureTest {

	private static final JavaClasses CLASSES = new ClassFileImporter()
		.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
		.importPackages("com.example.layered");

	@Test
	void layersOnlyDependDownward() {
		layeredArchitecture().consideringOnlyDependenciesInLayers()
			.withOptionalLayers(true)
			.layer("Controller").definedBy("com.example.layered..controller..")
			.layer("Service").definedBy("com.example.layered..service..")
			.layer("Repository").definedBy("com.example.layered..repository..")
			.whereLayer("Controller").mayNotBeAccessedByAnyLayer()
			.whereLayer("Service").mayOnlyBeAccessedByLayers("Controller")
			.whereLayer("Repository").mayOnlyBeAccessedByLayers("Service")
			.check(CLASSES);
	}

	@Test
	void packagesAreFreeOfCycles() {
		slices().matching("com.example.layered.(**)").should().beFreeOfCycles().allowEmptyShould(true).check(CLASSES);
	}

}
