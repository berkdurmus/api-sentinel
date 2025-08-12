(ns api-sentinel.core
  (:gen-class)
  (:require [clojure.tools.cli :refer [parse-opts]]
            [clojure.string :as str]
            [taoensso.timbre :as log]
            [api-sentinel.cli :as cli]
            [api-sentinel.config.manager :as config]))

(def cli-options
  [["-h" "--help" "Show help message"]
   ["-v" "--version" "Show version"]
   ["-c" "--config FILE" "Configuration file path"
    :default "config.edn"
    :validate [#(.exists (clojure.java.io/file %)) "Config file must exist"]]
   [nil "--verbose" "Enable verbose logging"
    :default false]])

(defn print-help
  "Print help message"
  [options-summary]
  (println "API Sentinel - Intelligent API Testing Tool")
  (println)
  (println "Usage: api-sentinel [options] <command> [command-options]")
  (println)
  (println "Commands:")
  (println "  generate    Generate test cases from OpenAPI spec")
  (println "  test        Run tests against an API")
  (println "  analyze     Analyze API responses and generate tests")
  (println "  validate    Validate OpenAPI specification")
  (println)
  (println "Options:")
  (println options-summary)
  (println)
  (println "Run 'api-sentinel <command> --help' for command-specific options"))

(defn print-version
  "Print version information"
  []
  (println "API Sentinel v0.1.0-SNAPSHOT"))

(defn setup-logging!
  "Configure logging based on verbosity"
  [verbose?]
  (log/set-config!
   {:min-level (if verbose? :debug :info)
    :ns-filter #{"api-sentinel.*"}
    :middleware []
    :output-fn (partial log/default-output-fn {:stacktrace-fonts {}})}))

(defn -main
  "Main entry point for API Sentinel"
  [& args]
  (let [{:keys [options arguments errors summary]} (parse-opts args cli-options :in-order true)]
    (cond
      errors
      (do (doseq [error errors]
            (println "Error:" error))
          (System/exit 1))
      
      (:help options)
      (do (print-help summary)
          (System/exit 0))
      
      (:version options)
      (do (print-version)
          (System/exit 0))
      
      (empty? arguments)
      (do (println "Error: No command specified")
          (println)
          (print-help summary)
          (System/exit 1))
      
      :else
      (let [command (first arguments)
            cmd-args (rest arguments)]
        (setup-logging! (:verbose options))
        (log/info "Starting API Sentinel with command:" command)
        
        (try
          (case command
            "generate" (cli/run-generate cmd-args options)
            "test" (cli/run-test cmd-args options)
            "analyze" (cli/run-analyze cmd-args options)
            "validate" (cli/run-validate cmd-args options)
            (do (println (str "Unknown command: " command))
                (print-help summary)
                (System/exit 1)))
          (catch Exception e
            (log/error e "Command execution failed")
            (when (:verbose options)
              (.printStackTrace e))
            (System/exit 1)))))))
