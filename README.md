# API Sentinel

**API Sentinel** is a powerful Clojure-based API testing tool that intelligently generates and executes test cases from OpenAPI specifications and real API responses.

## Features

### 🚀 Core Capabilities

- **OpenAPI-Driven Testing**: Generate comprehensive test suites from OpenAPI 3.0/3.1 and Swagger 2.0 specifications
- **Intelligent Test Generation**: Creates tests for:
  - Valid requests (happy path)
  - Invalid parameters (edge cases)  
  - Boundary value testing
  - Required vs optional field testing
  - Property-based testing with random valid inputs
- **Response Analysis**: Learn from actual API responses to build regression test suites
- **Multiple Test Types**: Support for functional, contract, negative, and performance testing
- **Parallel Execution**: Run tests concurrently for faster feedback
- **Rich Reporting**: Generate reports in console, JSON, and HTML formats
- **Retry Mechanisms**: Configurable retry with exponential backoff
- **Extensible Architecture**: Easy to extend with custom generators and assertions

### 📊 Reporting Options

- **Console Reporter**: Real-time colored output with progress indicators
- **JSON Reporter**: Machine-readable reports for CI/CD integration
- **HTML Reporter**: Beautiful visual reports with charts and detailed failure analysis

## Installation

### Prerequisites

- Java 8 or higher
- Leiningen 2.9.0 or higher

### Building from Source

```bash
# Clone the repository
git clone https://github.com/yourusername/api-sentinel.git
cd api-sentinel

# Install dependencies
lein deps

# Run tests
lein test

# Build standalone JAR
lein uberjar
```

## Usage

### Command Line Interface

API Sentinel provides a comprehensive CLI with multiple commands:

#### Generate Tests from OpenAPI Spec

```bash
# Basic generation
lein run generate --spec api.yaml --output tests.edn

# With filtering and options
lein run generate \
  --spec api.yaml \
  --output tests.json \
  --format json \
  --test-types valid,invalid,boundary \
  --num-cases 5 \
  --tags users,auth \
  --operations getUserById,createUser
```

#### Run Tests

```bash
# Run generated tests
lein run test --tests tests.edn --endpoint https://api.example.com

# Generate and run tests from spec
lein run test \
  --spec api.yaml \
  --endpoint https://api.example.com \
  --reporter html \
  --output report.html \
  --parallel \
  --max-threads 20

# With retry mechanism
lein run test \
  --tests tests.edn \
  --endpoint https://api.example.com \
  --retry \
  --max-retries 3
```

#### Validate OpenAPI Specification

```bash
lein run validate --spec api.yaml --strict
```

#### Analyze API Responses (Coming Soon)

```bash
lein run analyze --input responses.json --generate-tests --test-output analyzed-tests.edn
```

### Using as a Library

```clojure
(require '[api-sentinel.openapi.parser :as parser]
         '[api-sentinel.generators.spec-generator :as gen]
         '[api-sentinel.runners.test-runner :as runner])

; Parse OpenAPI spec
(def spec (parser/parse-spec "api.yaml"))

; Generate test suite
(def test-suite (gen/generate-test-suite 
                  spec 
                  {:test-types [:valid :invalid :boundary]
                   :num-cases-per-type 5}))

; Run tests
(def results (runner/execute-test-suite 
               test-suite
               {:api {:base-url "https://api.example.com"}
                :test {:parallel true
                       :max-threads 10}}))
```

## Configuration

API Sentinel uses EDN configuration files for advanced settings:

### Example Configuration (config.edn)

```clojure
{:api {:base-url "https://api.example.com"
       :timeout 30000
       :headers {"Authorization" "Bearer YOUR_TOKEN"
                 "X-API-Key" "YOUR_API_KEY"}
       :follow-redirects? true}
 
 :test {:parallel true
        :max-threads 20
        :retry-on-failure true
        :retry {:max-retries 3
                :initial-delay 1000
                :max-delay 30000
                :multiplier 2}}
 
 :generation {:strategy :comprehensive  ; :basic, :comprehensive, :exhaustive
              :test-types [:valid :invalid :boundary :null]
              :num-cases-per-type 5
              :max-examples 100
              :seed 42}
 
 :reporting {:formats [:console :json :html]
             :verbose true
             :output-dir "./reports"
             :include-request-details true
             :include-response-body false}
 
 :validation {:strict true
              :warn-on-missing-examples true
              :check-response-schemas true}}
```

### Environment Variables

Configuration can also be set via environment variables:

```bash
export API_SENTINEL_API_BASE_URL=https://api.example.com
export API_SENTINEL_API_TIMEOUT=60000
export API_SENTINEL_TEST_PARALLEL=true
export API_SENTINEL_TEST_MAX_THREADS=20
```

## Test Generation Strategies

### Test Types

1. **Valid Tests**: Generate valid requests according to the schema
2. **Invalid Tests**: Test with invalid data types, formats, and values
3. **Boundary Tests**: Test edge cases and limits
4. **Null Tests**: Test nullable fields and optional parameters
5. **Security Tests**: Test authentication and authorization
6. **Performance Tests**: Measure response times and throughput

### Generation Strategies

- **Basic**: Minimal test coverage for quick validation
- **Comprehensive**: Balanced coverage with good variety
- **Exhaustive**: Maximum coverage including all edge cases

## Assertions

API Sentinel supports various assertion types:

```clojure
{:expected-response 
 {:status [200 201]  ; Expected status codes
  :headers {"Content-Type" "application/json"}
  :body-fields {"id" 123
                "status" "active"}
  :schema {:type "object"
           :properties {:id {:type "integer"}
                        :name {:type "string"}}}
  :max-response-time 1000  ; milliseconds
  :contains "success"
  :json-paths {"$.data.id" 123
               "$.meta.count" 10}
  :custom [{:predicate (fn [response] 
                          (> (count (:body response)) 0))
            :description "Response body should not be empty"}]}}
```

## Examples

### Example OpenAPI Spec

```yaml
openapi: 3.0.0
info:
  title: User API
  version: 1.0.0
servers:
  - url: https://api.example.com/v1
paths:
  /users/{userId}:
    get:
      operationId: getUserById
      parameters:
        - name: userId
          in: path
          required: true
          schema:
            type: integer
      responses:
        '200':
          description: User found
          content:
            application/json:
              schema:
                type: object
                properties:
                  id:
                    type: integer
                  name:
                    type: string
                  email:
                    type: string
                    format: email
```

### Generated Test Cases

```clojure
[{:id "getUserById-valid-1234567890"
  :operation-id "getUserById"
  :description "valid test for getUserById"
  :test-type :valid
  :method :get
  :path "/users/{userId}"
  :parameters {:path {:userId 42}}
  :expected-response {:status [200]}}
 
 {:id "getUserById-invalid-1234567891"
  :operation-id "getUserById"
  :description "invalid test for getUserById"
  :test-type :invalid
  :method :get
  :path "/users/{userId}"
  :parameters {:path {:userId "not-a-number"}}
  :expected-response {:status [400 422]}}]
```

## Architecture

```
api-sentinel/
├── openapi/          # OpenAPI parsing and validation
├── generators/       # Test case generation
├── http/            # HTTP client wrapper
├── runners/         # Test execution engine
├── reporters/       # Result reporting
└── config/          # Configuration management
```

## Development

### Running Tests

```bash
# Run all tests
lein test

# Run specific namespace
lein test api-sentinel.openapi.parser-test

# Run with coverage
lein cloverage
```

### REPL Development

```bash
lein repl

; Load and test components
(require '[api-sentinel.core :as core] :reload)
(require '[api-sentinel.openapi.parser :as parser] :reload)

; Parse a spec
(def spec (parser/parse-spec "examples/petstore.yaml"))

; Inspect operations
(map :operation-id (:operations spec))
```

## Contributing

Contributions are welcome! Please feel free to submit a Pull Request.

1. Fork the repository
2. Create your feature branch (`git checkout -b feature/AmazingFeature`)
3. Commit your changes (`git commit -m 'Add some AmazingFeature'`)
4. Push to the branch (`git push origin feature/AmazingFeature`)
5. Open a Pull Request

## Roadmap

- [ ] Response analysis and learning
- [ ] GraphQL support
- [ ] WebSocket testing
- [ ] gRPC support
- [ ] Load testing capabilities
- [ ] Integration with popular CI/CD platforms
- [ ] Web UI for test management
- [ ] Test data management
- [ ] Mock server generation

## License

This project is licensed under the MIT License - see the LICENSE file for details.

## Acknowledgments

- Built with Clojure and love ❤️
- Inspired by tools like Postman, REST Assured, and Karate
- Thanks to the Clojure community for excellent libraries

## Support

For issues, questions, or suggestions, please [open an issue](https://github.com/yourusername/api-sentinel/issues) on GitHub.
