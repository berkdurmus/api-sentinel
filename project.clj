(defproject api-sentinel "0.1.0-SNAPSHOT"
  :description "API Sentinel - Intelligent API testing tool that generates test cases from OpenAPI specs and API responses"
  :url "https://github.com/yourusername/api-sentinel"
  :license {:name "MIT License"
            :url "https://opensource.org/licenses/MIT"}
  
  :dependencies [[org.clojure/clojure "1.11.1"]
                 
                 ; HTTP Client
                 [clj-http "3.12.3"]
                 
                 ; JSON/YAML Processing
                 [cheshire "5.12.0"]
                 [clj-commons/clj-yaml "1.0.29"]
                 
                 ; OpenAPI Processing
                 [io.swagger.parser.v3/swagger-parser "2.1.16"]
                 
                 ; Data Generation & Validation
                 [org.clojure/test.check "1.1.1"]
                 [prismatic/schema "1.4.1"]
                 [metosin/malli "0.13.0"]
                 
                 ; CLI
                 [org.clojure/tools.cli "1.0.219"]
                 
                 ; HTML Generation
                 [hiccup "2.0.0"]
                 
                 ; Logging
                 [com.taoensso/timbre "6.3.1"]
                 
                 ; Async
                 [org.clojure/core.async "1.6.681"]
                 
                 ; Date/Time
                 [clj-time "0.15.2"]]
  
  :plugins [[lein-ancient "0.7.0"]
            [lein-cljfmt "0.9.2"]
            [lein-kibit "0.1.8"]]
  
  :main ^:skip-aot api-sentinel.core
  :target-path "target/%s"
  
  :profiles {:uberjar {:aot :all
                       :jvm-opts ["-Dclojure.compiler.direct-linking=true"]}
             :dev {:dependencies [[midje "1.10.9"]
                                  [ring/ring-mock "0.4.0"]]
                   :plugins [[lein-midje "3.2.2"]]}}
  
  :aliases {"test-all" ["midje"]
            "format" ["cljfmt" "fix"]
            "lint" ["kibit"]}
  
  :repl-options {:init-ns api-sentinel.core})
