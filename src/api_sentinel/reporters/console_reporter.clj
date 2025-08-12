(ns api-sentinel.reporters.console-reporter
  (:require [clojure.string :as str]))

(def colors
  {:reset "\u001B[0m"
   :bold "\u001B[1m"
   :red "\u001B[31m"
   :green "\u001B[32m"
   :yellow "\u001B[33m"
   :blue "\u001B[34m"
   :cyan "\u001B[36m"
   :gray "\u001B[90m"})

(defn colorize
  "Apply color to text"
  [text color]
  (str (get colors color "") text (:reset colors)))

(defn print-header
  "Print test suite header"
  [test-suite]
  (println)
  (println (colorize "═══════════════════════════════════════════════════════" :blue))
  (println (colorize "           API SENTINEL - Test Execution" :bold))
  (println (colorize "═══════════════════════════════════════════════════════" :blue))
  (println)
  (when-let [info (:spec-info test-suite)]
    (println "API:" (colorize (or (:title info) "Unknown") :cyan))
    (println "Version:" (:version info)))
  (println "Total Tests:" (count (:test-cases test-suite)))
  (println (colorize "───────────────────────────────────────────────────────" :gray))
  (println))

(defn print-test-progress
  "Print progress for a single test"
  [{:keys [test-id passed? duration]}]
  (let [status-symbol (if passed? 
                         (colorize "✓" :green)
                         (colorize "✗" :red))
        status-text (if passed? "PASS" "FAIL")
        status-color (if passed? :green :red)]
    (println (str status-symbol " "
                  (colorize status-text status-color) " "
                  test-id " "
                  (colorize (str "(" duration "ms)") :gray)))))

(defn print-assertion-failure
  "Print details of assertion failure"
  [assertion]
  (println (str "    " (colorize "↳" :red) " "
                (:type assertion) ": " (:message assertion)))
  (when (:expected assertion)
    (println (str "      Expected: " (colorize (str (:expected assertion)) :green))))
  (when (:actual assertion)
    (println (str "      Actual:   " (colorize (str (:actual assertion)) :red)))))

(defn print-test-details
  "Print detailed test result"
  [test-result]
  (let [passed? (:passed? test-result)
        color (if passed? :green :red)
        symbol (if passed? "✓" "✗")]
    (println)
    (println (colorize (str "─── Test: " (:test-id test-result) " ───") :bold))
    (println "Operation:" (:operation-id test-result))
    (println "Type:" (:test-type test-result))
    (println "Method:" (colorize (str/upper-case (name (:method (:request test-result)))) :cyan)
             (:path (:request test-result)))
    (println "Status:" (colorize (str symbol " " (if passed? "PASSED" "FAILED")) color))
    (println "Response:" (:status (:response test-result)) 
             (colorize (str "(" (:duration test-result) "ms)") :gray))
    
    (when-not passed?
      (println)
      (println (colorize "Assertion Failures:" :yellow))
      (doseq [assertion (filter (complement :passed?) (:assertions test-result))]
        (print-assertion-failure assertion)))
    
    (println (colorize "───────────────────────────────────────────────────────" :gray))))

(defn print-summary
  "Print test execution summary"
  [summary]
  (let [pass-rate (* 100 (:pass-rate summary))
        color (cond
                (>= pass-rate 90) :green
                (>= pass-rate 70) :yellow
                :else :red)]
    (println)
    (println (colorize "═══════════════════════════════════════════════════════" :blue))
    (println (colorize "                    TEST SUMMARY" :bold))
    (println (colorize "═══════════════════════════════════════════════════════" :blue))
    (println)
    (println "Total Tests:  " (:total-tests summary))
    (println "Passed:       " (colorize (str (:passed summary)) :green))
    (println "Failed:       " (colorize (str (:failed summary)) :red))
    (println "Pass Rate:    " (colorize (format "%.1f%%" pass-rate) color))
    (println)
    
    (when (seq (:by-test-type summary))
      (println (colorize "By Test Type:" :bold))
      (doseq [[type stats] (:by-test-type summary)]
        (println (format "  %-12s: %d/%d passed" 
                         (name type) 
                         (:passed stats) 
                         (:total stats)))))
    
    (when-let [perf (:performance summary)]
      (println)
      (println (colorize "Performance:" :bold))
      (println (format "  Min: %dms  Max: %dms  Avg: %.1fms"
                       (:min-duration perf)
                       (:max-duration perf)
                       (:avg-duration perf)))
      (println (format "  Total Duration: %.2fs" 
                       (/ (:total-duration perf) 1000.0))))
    
    (println (colorize "═══════════════════════════════════════════════════════" :blue))))

(defn print-results
  "Print complete test results"
  [results]
  (let [failed-tests (filter (complement :passed?) (:test-results results))]
    
    ; Print progress for each test
    (println (colorize "\nTest Execution:" :bold))
    (doseq [test-result (:test-results results)]
      (print-test-progress test-result))
    
    ; Print details for failed tests
    (when (seq failed-tests)
      (println)
      (println (colorize "\n═══ FAILED TESTS ═══" :red))
      (doseq [test-result failed-tests]
        (print-test-details test-result)))
    
    ; Print summary
    (print-summary (:summary results))
    
    ; Final status
    (println)
    (if (zero? (:failed-tests results))
      (println (colorize "✅ All tests passed!" :green))
      (println (colorize (str "❌ " (:failed-tests results) " test(s) failed") :red)))
    (println)))

(defn print-live-progress
  "Print live progress during test execution"
  [{:keys [current total test-id]}]
  (print (str "\r" (colorize "[" :gray)
              (colorize (format "%3d/%3d" current total) :cyan)
              (colorize "]" :gray)
              " Running: " test-id "                    "))
  (flush))

(defn clear-line
  "Clear the current line"
  []
  (print "\r                                                                            \r")
  (flush))
