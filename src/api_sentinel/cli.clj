(ns api-sentinel.cli
  (:require [clojure.tools.cli :refer [parse-opts]]
            [clojure.java.io :as io]
            [clojure.edn :as edn]
            [cheshire.core :as json]
            [clj-yaml.core :as yaml]
            [taoensso.timbre :as log]
            [api-sentinel.openapi.parser :as parser]
            [api-sentinel.generators.spec-generator :as spec-gen]
            [api-sentinel.runners.test-runner :as runner]
            [api-sentinel.reporters.console-reporter :as console]
            [api-sentinel.reporters.json-reporter :as json-report]
            [api-sentinel.reporters.html-reporter :as html-report]
            [api-sentinel.config.manager :as config]
            [api-sentinel.analyzers.response-analyzer :as analyzer]
            [api-sentinel.generators.response-generator :as response-gen]))

;; Generate command options
(def generate-options
  [["-s" "--spec FILE" "OpenAPI specification file (required)"
    :validate [#(.exists (io/file %)) "Spec file must exist"]]
   ["-o" "--output FILE" "Output file for generated tests"
    :default "generated-tests.edn"]
   ["-f" "--format FORMAT" "Output format (edn, json, yaml)"
    :default "edn"
    :validate [#{"edn" "json" "yaml"} "Must be edn, json, or yaml"]]
   ["-t" "--test-types TYPES" "Comma-separated test types to generate"
    :default [:valid :invalid :boundary]
    :parse-fn #(if (string? %)
                 (vec (map keyword (clojure.string/split % #",")))
                 %)]
   ["-n" "--num-cases NUM" "Number of test cases per type"
    :default 3
    :parse-fn #(Integer/parseInt %)]
   [nil "--tags TAGS" "Filter operations by tags (comma-separated)"
    :id :tags
    :parse-fn #(clojure.string/split % #",")]
   [nil "--operations OPS" "Filter specific operations (comma-separated)"
    :id :operations
    :parse-fn #(clojure.string/split % #",")]
   ["-h" "--help" "Show help for generate command"]])

;; Test command options
(def test-options
  [["-s" "--spec FILE" "OpenAPI specification file"
    :validate [#(.exists (io/file %)) "Spec file must exist"]]
   ["-t" "--tests FILE" "Test cases file"
    :validate [#(.exists (io/file %)) "Test file must exist"]]
   ["-e" "--endpoint URL" "API endpoint base URL"
    :validate [#(try (java.net.URL. %) true (catch Exception _ false)) 
               "Must be a valid URL"]]
   ["-r" "--reporter TYPE" "Reporter type (console, json, html, all)"
    :default "console"
    :validate [#{"console" "json" "html" "all"} "Invalid reporter type"]]
   ["-o" "--output FILE" "Output file for reports"]
   [nil "--parallel" "Run tests in parallel"
    :id :parallel
    :default false]
   [nil "--max-threads NUM" "Maximum parallel threads"
    :id :max-threads
    :default 10
    :parse-fn #(Integer/parseInt %)]
   [nil "--retry" "Retry failed requests"
    :id :retry
    :default false]
   [nil "--max-retries NUM" "Maximum retry attempts"
    :id :max-retries
    :default 3
    :parse-fn #(Integer/parseInt %)]
   ["-h" "--help" "Show help for test command"]])

;; Analyze command options
(def analyze-options
  [["-i" "--input FILE" "Input file with API responses (required)"
    :validate [#(.exists (io/file %)) "Input file must exist"]]
   ["-o" "--output FILE" "Output file for analysis results"
    :default "analysis-results.edn"]
   [nil "--generate-tests" "Generate test cases from analysis"
    :id :generate-tests
    :default false]
   [nil "--test-output FILE" "Output file for generated tests"
    :id :test-output
    :default "analyzed-tests.edn"]
   ["-f" "--format FORMAT" "Output format (edn, json)"
    :default "edn"
    :validate [#{"edn" "json"} "Must be edn or json"]]
   ["-h" "--help" "Show help for analyze command"]])

;; Validate command options
(def validate-options
  [["-s" "--spec FILE" "OpenAPI specification file (required)"
    :validate [#(.exists (io/file %)) "Spec file must exist"]]
   [nil "--strict" "Enable strict validation"
    :id :strict
    :default false]
   ["-h" "--help" "Show help for validate command"]])

(defn load-file-content
  "Load content from file based on extension"
  [file-path]
  (let [content (slurp file-path)
        lower-path (clojure.string/lower-case file-path)]
    (cond
      (clojure.string/ends-with? lower-path ".edn")
      (edn/read-string content)
      
      (clojure.string/ends-with? lower-path ".json")
      (json/parse-string content true)
      
      (or (clojure.string/ends-with? lower-path ".yaml")
          (clojure.string/ends-with? lower-path ".yml"))
      (yaml/parse-string content)
      
      :else
      (throw (ex-info "Unsupported file format" {:file file-path})))))

(defn save-file-content
  "Save content to file in specified format"
  [file-path content format]
  (let [formatted-content
        (case format
          "edn" (with-out-str (clojure.pprint/pprint content))
          "json" (json/generate-string content {:pretty true})
          "yaml" (yaml/generate-string content)
          (str content))]
    (spit file-path formatted-content)
    (log/info "Saved output to:" file-path)))

(defn run-generate
  "Run the generate command"
  [args parent-options]
  (let [{:keys [options arguments errors summary]} 
        (parse-opts args generate-options)]
    (cond
      errors
      (do (doseq [error errors]
            (println "Error:" error))
          (System/exit 1))
      
      (:help options)
      (do (println "Generate test cases from OpenAPI specification\n")
          (println "Usage: api-sentinel generate [options]\n")
          (println summary)
          (System/exit 0))
      
      (not (:spec options))
      (do (println "Error: OpenAPI spec file is required")
          (println summary)
          (System/exit 1))
      
      :else
      (try
        (log/info "Generating test cases from:" (:spec options))
        
        ; Parse OpenAPI spec
        (let [parsed-spec (parser/parse-spec (:spec options))
              
              ; Filter operations if specified
              filtered-ops (cond-> (:operations parsed-spec)
                             (:tags options)
                             (filter #(some (set (:tags options)) (:tags %)))
                             
                             (:operations options)
                             (filter #(contains? (set (:operations options)) 
                                                 (:operation-id %))))
              
              ; Generate test suite
              test-suite (spec-gen/generate-test-suite
                          (assoc parsed-spec :operations filtered-ops)
                          {:test-types (:test-types options)
                           :num-cases-per-type (:num-cases options)})]
          
          ; Save generated tests
          (save-file-content (:output options) test-suite (:format options))
          
          (println "\n✅ Test generation complete!")
          (println "  Total operations:" (count filtered-ops))
          (println "  Total test cases:" (:total-test-cases test-suite))
          (println "  Output saved to:" (:output options)))
        
        (catch Exception e
          (log/error e "Test generation failed")
          (println "❌ Test generation failed:" (.getMessage e))
          (System/exit 1))))))

(defn run-test
  "Run the test command"
  [args parent-options]
  (let [{:keys [options arguments errors summary]} 
        (parse-opts args test-options)]
    (cond
      errors
      (do (doseq [error errors]
            (println "Error:" error))
          (System/exit 1))
      
      (:help options)
      (do (println "Run API tests\n")
          (println "Usage: api-sentinel test [options]\n")
          (println summary)
          (System/exit 0))
      
      (not (or (:spec options) (:tests options)))
      (do (println "Error: Either --spec or --tests must be provided")
          (println summary)
          (System/exit 1))
      
      :else
      (try
        (log/info "Starting test execution")
        
        ; Load or generate test suite
        (let [test-suite (if (:tests options)
                           (load-file-content (:tests options))
                           (let [parsed-spec (parser/parse-spec (:spec options))]
                             (spec-gen/generate-test-suite parsed-spec {})))
              
              ; Prepare configuration
              config {:api {:base-url (:endpoint options)}
                      :test {:parallel (:parallel options)
                             :max-threads (:max-threads options)
                             :retry-on-failure (:retry options)
                             :retry {:max-retries (:max-retries options)}}}
              
              ; Run tests
              _ (when (= (:reporter options) "console")
                  (console/print-header test-suite))
              
              results (runner/execute-test-suite test-suite config)]
          
          ; Generate reports
          (case (:reporter options)
            "console" (console/print-results results)
            "json" (if (:output options)
                     (json-report/save-report results (:output options))
                     (println (json-report/generate-report results)))
            "html" (html-report/generate-html-report 
                    results 
                    (or (:output options) "test-report.html"))
            "all" (do (console/print-results results)
                      (when (:output options)
                        (json-report/save-report 
                         results 
                         (clojure.string/replace (:output options) #"\.[^.]+$" ".json"))
                        (html-report/generate-html-report 
                         results 
                         (clojure.string/replace (:output options) #"\.[^.]+$" ".html")))))
          
          ; Exit with appropriate code
          (System/exit (if (= (:passed-tests results) (:total-tests results)) 0 1)))
        
        (catch Exception e
          (log/error e "Test execution failed")
          (println "❌ Test execution failed:" (.getMessage e))
          (System/exit 1))))))

(defn run-analyze
  "Run the analyze command"
  [args parent-options]
  (let [{:keys [options arguments errors summary]} 
        (parse-opts args analyze-options)]
    (cond
      errors
      (do (doseq [error errors]
            (println "Error:" error))
          (System/exit 1))
      
      (:help options)
      (do (println "Analyze API responses\n")
          (println "Usage: api-sentinel analyze [options]\n")
          (println summary)
          (System/exit 0))
      
      (not (:input options))
      (do (println "Error: Input file is required")
          (println summary)
          (System/exit 1))
      
      :else
      (try
        (log/info "Analyzing API responses from:" (:input options))
        
        (let [responses (load-file-content (:input options))
              analysis-report (analyzer/create-analysis-report responses)
              test-suite (when (:generate-tests options)
                           (response-gen/generate-comprehensive-suite responses))]
          
          ; Save analysis results
          (save-file-content (:output options) analysis-report (:format options))
          
          ; Save generated tests if requested
          (when (:generate-tests options)
            (save-file-content (:test-output options) test-suite (:format options)))
          
          (println "\n✅ Response analysis complete!")
          (println "  Total responses analyzed:" (:total-responses (:summary analysis-report)))
          (println "  Unique endpoints found:" (:unique-endpoints (:summary analysis-report)))
          (println "  Analysis saved to:" (:output options))
          
          (when (:generate-tests options)
            (println "  Generated test cases:" (count (:test-cases test-suite)))
            (println "  Tests saved to:" (:test-output options))))
        
        (System/exit 0)
        
        (catch Exception e
          (log/error e "Analysis failed")
          (println "❌ Analysis failed:" (.getMessage e))
          (System/exit 1))))))

(defn run-validate
  "Run the validate command"
  [args parent-options]
  (let [{:keys [options arguments errors summary]} 
        (parse-opts args validate-options)]
    (cond
      errors
      (do (doseq [error errors]
            (println "Error:" error))
          (System/exit 1))
      
      (:help options)
      (do (println "Validate OpenAPI specification\n")
          (println "Usage: api-sentinel validate [options]\n")
          (println summary)
          (System/exit 0))
      
      (not (:spec options))
      (do (println "Error: OpenAPI spec file is required")
          (println summary)
          (System/exit 1))
      
      :else
      (try
        (log/info "Validating OpenAPI spec:" (:spec options))
        
        (let [parsed-spec (parser/parse-spec (:spec options))]
          (println "\n✅ OpenAPI specification is valid!")
          (println "\nSpecification Info:")
          (println "  Title:" (get-in parsed-spec [:info :title]))
          (println "  Version:" (get-in parsed-spec [:info :version]))
          (println "  Total Operations:" (count (:operations parsed-spec)))
          (println "\nOperations by Method:")
          (doseq [[method ops] (group-by :method (:operations parsed-spec))]
            (println (str "  " (clojure.string/upper-case (name method)) ": " 
                          (count ops)))))
        
        (catch Exception e
          (log/error e "Validation failed")
          (println "❌ Validation failed:" (.getMessage e))
          (System/exit 1))))))
