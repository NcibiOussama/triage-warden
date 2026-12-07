package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Roadmap B8b: which method of the code handles the URL of a DAST alert. */
class RouteIndexTests {

	private static final String SPRING = """
			package shop;

			@RestController("productController")
			@RequestMapping("/api/products")
			class ProductController {

				@GetMapping
				List<Product> all() {
					return repository.findAll();
				}

				@GetMapping(value = "/{id}", produces = "application/json")
				Product one(@PathVariable Long id) {
					return repository.find(id);
				}

				@GetMapping("/search")
				List<Product> search(@RequestParam(value = "q") String q,
						@RequestParam(defaultValue = "name") String sort) {
					String sql = "select * from product where name like '%" + q + "%' order by " + sort;
					return jdbc.query(sql, mapper);
				}

				@RequestMapping(path = "/{id}", method = RequestMethod.DELETE)
				void delete(@PathVariable Long id) {
					repository.delete(id);
				}
			}
			""";

	private static final String EXPRESS = """
			const router = express.Router();

			router.get('/orders/:id', async (req, res) => {
			  const order = await db.query(`select * from orders where id = ${req.params.id}`);
			  res.json(order);
			});

			router.post("/orders", createOrder);
			""";

	private static final String FLASK = """
			from flask import Flask

			app = Flask(__name__)


			@app.route("/login", methods=["POST"])
			def login():
			    user = request.form["user"]
			    return check(user)


			@app.get("/profile/<int:user_id>")
			async def profile(user_id):
			    return load(user_id)

			print("done")
			""";

	private static final String NEST = """
			@Controller('users')
			export class UsersController {
			  @Get(':id')
			  findOne(@Param('id') id: string) {
			    return this.users.find(id);
			  }
			}
			""";

	@Test
	void findsSpringRoutesWithTheClassPathAndTheirMethodBody() {
		RouteIndex index = indexOf("src/main/java/shop/ProductController.java", SPRING);

		assertThat(index.size()).isEqualTo(4);
		RouteIndex.Route search = index.match("GET", "https://shop.test/api/products/search?q=x&sort=name").orElseThrow();
		assertThat(search.file()).isEqualTo("src/main/java/shop/ProductController.java");
		assertThat(search.startLine()).isEqualTo(18);
		assertThat(search.endLine()).isEqualTo(22);
		// The fixed "search" beats the parameter "{id}".
		assertThat(index.match("GET", "https://shop.test/api/products/12").orElseThrow().startLine()).isEqualTo(13);
		assertThat(index.match("DELETE", "https://shop.test/api/products/12").orElseThrow().startLine()).isEqualTo(25);
		assertThat(index.match("GET", "https://shop.test/api/products").orElseThrow().startLine()).isEqualTo(8);
		// The value of @RestController is a bean name, not a path; a parameter's value is not a path either.
		assertThat(index.match("GET", "https://shop.test/productController/api/products/search")).isPresent();
		assertThat(index.match("GET", "https://shop.test/q")).isEmpty();
	}

	@Test
	void aRouteMountedUnderAPrefixElsewhereStillMatches() {
		RouteIndex index = indexOf("server/routes/orders.js", EXPRESS);

		// app.use('/api', router) in another file, and a context path: the end of the path matches.
		RouteIndex.Route order = index.match("GET", "https://shop.test/v2/api/orders/77").orElseThrow();
		assertThat(order.startLine()).isEqualTo(3);
		assertThat(order.endLine()).isEqualTo(6);
		RouteIndex.Route create = index.match("POST", "https://shop.test/api/orders").orElseThrow();
		assertThat(create.startLine()).isEqualTo(create.endLine()).isEqualTo(8);
		assertThat(index.match("PUT", "https://shop.test/api/orders")).isEmpty();
	}

	@Test
	void findsFlaskAndFastApiRoutesWithTheFunctionBody() {
		RouteIndex index = indexOf("app/views.py", FLASK);

		RouteIndex.Route login = index.match("POST", "https://a.test/login").orElseThrow();
		assertThat(login.startLine()).isEqualTo(7);
		assertThat(login.endLine()).isEqualTo(9);
		assertThat(index.match("GET", "https://a.test/login")).isEmpty();
		assertThat(index.match("GET", "https://a.test/profile/5").orElseThrow().startLine()).isEqualTo(13);
	}

	@Test
	void findsNestRoutes() {
		RouteIndex index = indexOf("src/users/users.controller.ts", NEST);

		RouteIndex.Route user = index.match("GET", "https://a.test/users/3").orElseThrow();
		assertThat(user.startLine()).isEqualTo(4);
		assertThat(user.endLine()).isEqualTo(6);
	}

	@Test
	void givesNoHandlerWhenTwoMatchEquallyWell() {
		RouteIndex index = new RouteIndex();
		index.offer("a/ItemsA.java", "class A {\n @GetMapping(\"/items\")\n List<A> a() {\n return x;\n }\n}\n");
		index.offer("b/ItemsB.java", "class B {\n @GetMapping(\"/items\")\n List<B> b() {\n return y;\n }\n}\n");

		assertThat(index.match("GET", "https://a.test/items")).isEmpty();
	}

	@Test
	void aParameterAloneAtTheEndOfAPathSaysNothing() {
		RouteIndex index = indexOf("x.js", "app.get('/:slug', page);\n");

		assertThat(index.match("GET", "https://a.test/blog/hello")).isEmpty();
		assertThat(index.match("GET", "https://a.test/hello")).isPresent();
	}

	@Test
	void skipsTestsDependenciesAndOtherFiles() {
		RouteIndex index = new RouteIndex();

		assertThat(index.wants("project/src/main/java/A.java")).isTrue();
		assertThat(index.wants("project/node_modules/express/lib/router.js")).isFalse();
		assertThat(index.wants("project/src/test/java/ATests.java")).isFalse();
		assertThat(index.wants("web/app.spec.ts")).isFalse();
		assertThat(index.wants("README.md")).isFalse();
	}

	@Test
	void readsThePathOfAUrl() {
		assertThat(RouteIndex.pathOf("https://a.test/x/y?q=1#top")).isEqualTo("/x/y");
		assertThat(RouteIndex.pathOf("https://a.test")).isEqualTo("/");
		assertThat(RouteIndex.segments("/api/{id}/<int:n>/:slug/x")).containsExactly("api", "*", "*", "*", "x");
	}

	private static RouteIndex indexOf(String file, String content) {
		RouteIndex index = new RouteIndex();
		assertThat(index.offer(file, content)).isTrue();
		return index;
	}
}
