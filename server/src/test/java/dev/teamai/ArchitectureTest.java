package dev.teamai;

import java.util.List;

import jakarta.persistence.Entity;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.data.repository.Repository;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.web.bind.annotation.RestController;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ArchitectureTest {

	private static final JavaClasses CLASSES = new ClassFileImporter()
		.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
		.importPackages("dev.teamai");

	private static final List<String> MODULES = List.of("common", "team", "ingest", "session", "board", "search", "teamdata");

	@Test
	void verifiesSpringModulithBoundaries() {
		ApplicationModules.of(TeamAiServerApplication.class).verify();
	}

	@Test
	void controllersDoNotDependOnRepositories() {
		noClasses().that()
			.resideInAPackage("..web..")
			.or()
			.areAnnotatedWith(RestController.class)
			.should()
			.dependOnClassesThat()
			.areAssignableTo(Repository.class)
			.orShould()
			.dependOnClassesThat()
			.haveSimpleNameEndingWith("Repository")
			.check(CLASSES);
	}

	@Test
	void controllersDoNotDependOnInternalPackagesOrEntities() {
		noClasses().that()
			.resideInAPackage("..web..")
			.or()
			.areAnnotatedWith(RestController.class)
			.should()
			.dependOnClassesThat()
			.resideInAPackage("..internal..")
			.orShould()
			.dependOnClassesThat()
			.areAnnotatedWith(Entity.class)
			.check(CLASSES);
	}

	@Test
	void repositoriesAndEntitiesLiveInInternalPackages() {
		classes().that()
			.areAssignableTo(Repository.class)
			.should()
			.resideInAPackage("..internal..")
			.check(CLASSES);

		classes().that()
			.areAnnotatedWith(Entity.class)
			.should()
			.resideInAPackage("..internal..")
			.check(CLASSES);
	}

	@Test
	void modulesDoNotAccessOtherModulesInternalOrWebPackages() {
		for (String module : MODULES) {
			noClasses().that()
				.resideOutsideOfPackage("dev.teamai." + module + "..")
				.should()
				.dependOnClassesThat()
				.resideInAnyPackage("dev.teamai." + module + ".internal..", "dev.teamai." + module + ".web..")
				.check(CLASSES);
		}
	}

	@Test
	void respectsModuleDependencyDirection() {
		noClasses().that()
			.resideInAPackage("dev.teamai.common..")
			.should()
			.dependOnClassesThat()
			.resideInAnyPackage("dev.teamai.team..", "dev.teamai.ingest..", "dev.teamai.session..",
					"dev.teamai.board..")
			.check(CLASSES);

		noClasses().that()
			.resideInAPackage("dev.teamai.team..")
			.should()
			.dependOnClassesThat()
			.resideInAnyPackage("dev.teamai.ingest..", "dev.teamai.session..", "dev.teamai.board..")
			.check(CLASSES);

		noClasses().that()
			.resideInAPackage("dev.teamai.ingest..")
			.should()
			.dependOnClassesThat()
			.resideInAnyPackage("dev.teamai.session..", "dev.teamai.board..")
			.check(CLASSES);

		noClasses().that()
			.resideInAPackage("dev.teamai.session..")
			.should()
			.dependOnClassesThat()
			.resideInAPackage("dev.teamai.board..")
			.check(CLASSES);
	}

}
