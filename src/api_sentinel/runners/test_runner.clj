(ns api-sentinel.runners.test-runner
  (:require [api-sentinel.http.client :as http]
            [api-sentinel.runners.assertions :as assert]
            [clojure.core.async :as async]
            [taoensso.timbre :as log]))

;; Forward declarations
(declare generate-summary)

(defn execute-single-test
  "Execute a single test case"
  [test-case config]
  (log/info "Executing test:" (:id test-case))
  (let [start-time (System/currentTimeMillis)
        
        ; Merge base configuration with test-specific settings
        request (merge test-case
                       {:headers (merge (get-in config [:api :headers])
                                        (:headers test-case))
                        :base-url (or (:base-url test-case)
                                      (get-in config [:api :base-url]))})
        
        ; Execute the request
        response (if (get-in config [:test :retry-on-failure])
                   (http/retry-request request (get-in config [:test :retry]))
                   (http/execute-test-request request))
        
        ; Run assertions
        assertions (assert/run-assertions response (:expected-response test-case))
        
        end-time (System/currentTimeMillis)
        duration (- end-time start-time)]
    
    {:test-id (:id test-case)
     :operation-id (:operation-id test-case)
     :test-type (:test-type test-case)
     :description (:description test-case)
     :request request
     :response response
     :assertions assertions
     :passed? (every? :passed? assertions)
     :duration duration
     :timestamp start-time}))

(defn execute-tests-sequential
  "Execute tests sequentially"
  [test-cases config progress-fn]
  (let [total (count test-cases)]
    (map-indexed
     (fn [idx test-case]
       (when progress-fn
         (progress-fn {:current (inc idx)
                       :total total
                       :test-id (:id test-case)}))
       (execute-single-test test-case config))
     test-cases)))

(defn execute-tests-parallel
  "Execute tests in parallel"
  [test-cases config progress-fn]
  (let [max-threads (get-in config [:test :max-threads] 10)
        total (count test-cases)
        completed (atom 0)
        results-chan (async/chan)
        test-chan (async/chan)]
    
    ; Feed test cases into channel
    (async/go
      (doseq [test-case test-cases]
        (async/>! test-chan test-case))
      (async/close! test-chan))
    
    ; Create worker threads
    (dotimes [_ max-threads]
      (async/go-loop []
        (when-let [test-case (async/<! test-chan)]
          (let [result (execute-single-test test-case config)]
            (swap! completed inc)
            (when progress-fn
              (progress-fn {:current @completed
                            :total total
                            :test-id (:id test-case)}))
            (async/>! results-chan result))
          (recur))))
    
    ; Collect results
    (let [results (atom [])]
      (dotimes [_ total]
        (when-let [result (async/<!! results-chan)]
          (swap! results conj result)))
      @results)))

(defn group-tests-by-dependency
  "Group tests based on dependencies"
  [test-cases]
  (let [independent (filter #(not (:depends-on %)) test-cases)
        dependent (filter :depends-on test-cases)]
    {:independent independent
     :dependent dependent}))

(defn execute-test-suite
  "Execute a complete test suite"
  [test-suite config]
  (log/info "Starting test suite execution"
            {:total-tests (count (:test-cases test-suite))})
  
  (let [progress-fn (fn [{:keys [current total test-id]}]
                      (log/info (str "Progress: " current "/" total
                                     " - Test: " test-id)))
        
        grouped (group-tests-by-dependency (:test-cases test-suite))
        
        ; Execute independent tests in parallel
        independent-results (if (get-in config [:test :parallel])
                              (execute-tests-parallel (:independent grouped)
                                                       config
                                                       progress-fn)
                              (execute-tests-sequential (:independent grouped)
                                                         config
                                                         progress-fn))
        
        ; Execute dependent tests sequentially
        dependent-results (execute-tests-sequential (:dependent grouped)
                                                     config
                                                     progress-fn)
        
        all-results (concat independent-results dependent-results)]
    
    {:suite-info (:spec-info test-suite)
     :config config
     :timestamp (java.util.Date.)
     :total-tests (count all-results)
     :passed-tests (count (filter :passed? all-results))
     :failed-tests (count (remove :passed? all-results))
     :test-results all-results
     :summary (generate-summary all-results)}))

(defn generate-summary
  "Generate test execution summary"
  [results]
  (let [total (count results)
        passed (count (filter :passed? results))
        failed (- total passed)
        by-type (group-by :test-type results)
        by-operation (group-by :operation-id results)
        durations (map :duration results)]
    
    {:total-tests total
     :passed passed
     :failed failed
     :pass-rate (if (zero? total) 0 (float (/ passed total)))
     
     :by-test-type (into {}
                          (map (fn [[type tests]]
                                 [type {:total (count tests)
                                        :passed (count (filter :passed? tests))
                                        :failed (count (remove :passed? tests))}])
                               by-type))
     
     :by-operation (into {}
                         (map (fn [[op tests]]
                                [op {:total (count tests)
                                     :passed (count (filter :passed? tests))
                                     :failed (count (remove :passed? tests))}])
                              by-operation))
     
     :performance {:min-duration (when (seq durations) (apply min durations))
                   :max-duration (when (seq durations) (apply max durations))
                   :avg-duration (when (seq durations)
                                   (/ (reduce + durations) (count durations)))
                   :total-duration (when (seq durations) (reduce + durations))}}))

(defn filter-failed-tests
  "Get only failed test results"
  [results]
  (filter (complement :passed?) results))

(defn get-failure-reasons
  "Extract failure reasons from test results"
  [results]
  (mapcat (fn [result]
            (when-not (:passed? result)
              (map (fn [assertion]
                     (when-not (:passed? assertion)
                       {:test-id (:test-id result)
                        :assertion-type (:type assertion)
                        :expected (:expected assertion)
                        :actual (:actual assertion)
                        :message (:message assertion)}))
                   (:assertions result))))
          results))

(defn rerun-failed-tests
  "Rerun only the failed tests"
  [test-results test-suite config]
  (let [failed-ids (set (map :test-id (filter-failed-tests test-results)))
        failed-tests (filter #(contains? failed-ids (:id %))
                             (:test-cases test-suite))]
    (log/info "Rerunning" (count failed-tests) "failed tests")
    (execute-test-suite (assoc test-suite :test-cases failed-tests) config)))

(defn validate-test-suite
  "Validate test suite before execution"
  [test-suite]
  (let [test-cases (:test-cases test-suite)
        errors (atom [])]
    
    ; Check for duplicate test IDs
    (let [ids (map :id test-cases)
          duplicates (filter #(> (count (filter #{%} ids)) 1) ids)]
      (when (seq duplicates)
        (swap! errors conj {:type :duplicate-ids
                            :ids (distinct duplicates)})))
    
    ; Check for missing required fields
    (doseq [test-case test-cases]
      (when-not (:method test-case)
        (swap! errors conj {:type :missing-field
                            :test-id (:id test-case)
                            :field :method}))
      (when-not (:path test-case)
        (swap! errors conj {:type :missing-field
                            :test-id (:id test-case)
                            :field :path})))
    
    ; Check for circular dependencies
    (let [deps-map (into {} (map (fn [tc] [(:id tc) (:depends-on tc)]) test-cases))]
      (doseq [[id deps] deps-map]
        (when (some #{id} (flatten (take 10 (iterate #(mapcat deps-map %) deps))))
          (swap! errors conj {:type :circular-dependency
                              :test-id id}))))
    
    (if (empty? @errors)
      {:valid? true}
      {:valid? false
       :errors @errors})))

(defn create-test-context
  "Create context for test execution with shared data"
  [initial-context]
  (atom initial-context))

(defn update-test-context!
  "Update test context with results from executed test"
  [context test-result]
  (swap! context assoc-in [:test-results (:test-id test-result)] test-result)
  (when-let [exports (:exports test-result)]
    (swap! context update :shared-data merge exports)))

(defn get-from-context
  "Get value from test context"
  [context path]
  (get-in @context path))
