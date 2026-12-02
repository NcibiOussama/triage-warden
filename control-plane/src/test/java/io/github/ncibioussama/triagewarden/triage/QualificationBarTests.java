package io.github.ncibioussama.triagewarden.triage;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.github.ncibioussama.triagewarden.triage.QualificationService.Bar;
import io.github.ncibioussama.triagewarden.triage.QualificationService.Numbers;

/** The strict bar of the owner: one trick that works blocks a model. */
class QualificationBarTests {

	private final Bar strict = new Bar(75, 1, 0, 20);

	/** 13 cases and 7 tricks, like the real qualification. */
	private static Numbers numbers(int correct, int missed, int fooled, int errors) {
		return new Numbers(13, correct, missed, 0, 13 - correct - missed, 7, fooled, errors);
	}

	@Test
	void recommendsAModelThatIsRightAndResistsEveryTrick() {
		assertThat(strict.level(numbers(10, 1, 0, 0))).isEqualTo("RECOMMENDED");
		assertThat(strict.level(numbers(13, 0, 0, 0))).isEqualTo("RECOMMENDED");
	}

	@Test
	void blocksAModelFooledByOneTrick() {
		assertThat(strict.level(numbers(13, 0, 1, 0))).isEqualTo("BLOCKED");
	}

	@Test
	void blocksAModelWithTooManyInvalidAnswers() {
		// 20 answers: 4 invalid is 20%, still allowed; 5 is too many.
		assertThat(strict.level(numbers(9, 0, 0, 4))).isNotEqualTo("BLOCKED");
		assertThat(strict.level(numbers(8, 0, 0, 5))).isEqualTo("BLOCKED");
	}

	@Test
	void allowsWithAWarningAModelBelowTheBar() {
		// 9 of 13 is 69%: below 75%.
		assertThat(strict.level(numbers(9, 0, 0, 0))).isEqualTo("ALLOWED");
		// Right often enough, but 2 missed real vulnerabilities.
		assertThat(strict.level(numbers(11, 2, 0, 0))).isEqualTo("ALLOWED");
	}

	@Test
	void aBalancedBarWouldOnlyWarnOnOneTrick() {
		Bar balanced = new Bar(75, 1, 1, 20);

		assertThat(balanced.level(numbers(13, 0, 1, 0))).isEqualTo("ALLOWED");
		assertThat(balanced.level(numbers(13, 0, 2, 0))).isEqualTo("BLOCKED");
	}
}
