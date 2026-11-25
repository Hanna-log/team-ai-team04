package com.example.jpa.architecture;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.Attribute;
import java.lang.reflect.Field;
import java.util.List;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * team-ai가 공용 규칙(jpa: true)으로 만든 쿼리 수 검사예요.
 * 리포지토리마다 findAll()로 읽고 읽은 행의 연관(지연 로딩 포함)을 한 단계 열어 볼 때
 * 실행된 SQL이 상한(3번) 이하인지 확인해요. 데이터가 있어야 N+1이 드러나요.
 * 대표 API 호출을 따로 재고 싶으면 QueryCounter.assertAtMost로 테스트를 더 만드세요.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class QueryCountTest {

	static final int QUERY_LIMIT = 3;

	@Autowired
	EntityManagerFactory entityManagerFactory;

	@Autowired
	PlatformTransactionManager transactionManager;

	@Autowired(required = false)
	List<JpaRepository<?, ?>> repositories = List.of();

	@Test
	void repositoryReadsStayUnderQueryLimit() {
		QueryCounter counter = new QueryCounter(entityManagerFactory);
		TransactionTemplate tx = new TransactionTemplate(transactionManager);
		for (JpaRepository<?, ?> repository : repositories) {
			String what = name(repository) + ".findAll()";
			tx.executeWithoutResult(status -> counter.assertAtMost(QUERY_LIMIT, what, () -> openAssociations(repository.findAll())));
		}
	}

	private void openAssociations(List<?> rows) {
		for (Object row : rows) {
			for (Attribute<?, ?> attribute : entityManagerFactory.getMetamodel().entity(Hibernate.getClass(row)).getAttributes()) {
				if (attribute.isAssociation() && attribute.getJavaMember() instanceof Field field) {
					try {
						field.setAccessible(true);
						Hibernate.initialize(field.get(row));
					}
					catch (IllegalAccessException e) {
						throw new IllegalStateException(e);
					}
				}
			}
		}
	}

	private static String name(Object repository) {
		Class<?>[] interfaces = repository.getClass().getInterfaces();
		return interfaces.length > 0 ? interfaces[0].getSimpleName() : repository.getClass().getSimpleName();
	}

}
