(ns api-sentinel.analyzers.response-analyzer-test
  (:require [clojure.test :refer :all]
            [api-sentinel.analyzers.response-analyzer :as analyzer]))

(deftest test-analyze-type
  (testing "Type analysis for different values"
    (is (= {:type :null} (analyzer/analyze-type nil)))
    (is (= {:type :boolean} (analyzer/analyze-type true)))
    (is (= {:type :boolean} (analyzer/analyze-type false)))
    
    (let [int-result (analyzer/analyze-type 42)]
      (is (= :integer (:type int-result)))
      (is (= 42 (:min int-result)))
      (is (= 42 (:max int-result))))
    
    (let [str-result (analyzer/analyze-type "hello")]
      (is (= :string (:type str-result)))
      (is (= 5 (:min-length str-result)))
      (is (= 5 (:max-length str-result))))
    
    (let [arr-result (analyzer/analyze-type [1 2 3])]
      (is (= :array (:type arr-result)))
      (is (= 3 (:min-items arr-result)))
      (is (= 3 (:max-items arr-result))))
    
    (let [obj-result (analyzer/analyze-type {:name "test" :age 30})]
      (is (= :object (:type obj-result)))
      (is (map? (:properties obj-result)))
      (is (contains? (:properties obj-result) :name))
      (is (contains? (:properties obj-result) :age)))))

(deftest test-detect-string-format
  (testing "String format detection"
    (is (= :date (analyzer/detect-string-format "2024-01-15")))
    (is (= :date-time (analyzer/detect-string-format "2024-01-15T10:30:00Z")))
    (is (= :email (analyzer/detect-string-format "test@example.com")))
    (is (= :url (analyzer/detect-string-format "https://example.com")))
    (is (= :uuid (analyzer/detect-string-format "550e8400-e29b-41d4-a716-446655440000")))
    (is (= :ipv4 (analyzer/detect-string-format "192.168.1.1")))
    (is (nil? (analyzer/detect-string-format "regular string")))))

(deftest test-merge-schemas
  (testing "Merging multiple schemas"
    (let [schema1 {:type :integer :min 5 :max 10}
          schema2 {:type :integer :min 3 :max 15}
          merged (analyzer/merge-schemas [schema1 schema2])]
      (is (= :integer (:type merged)))
      (is (= 3 (:min merged)))
      (is (= 15 (:max merged))))
    
    (let [schema1 {:type :string :min-length 2 :max-length 5}
          schema2 {:type :string :min-length 3 :max-length 10}
          merged (analyzer/merge-schemas [schema1 schema2])]
      (is (= :string (:type merged)))
      (is (= 2 (:min-length merged)))
      (is (= 10 (:max-length merged))))))

(deftest test-analyze-response
  (testing "Analyzing a complete response"
    (let [response {:status 200
                    :headers {"Content-Type" "application/json"
                              "X-Request-Id" "123"}
                    :body {:id 1 :name "Test"}
                    :request-info {:method :get :path "/test"}}
          analyzed (analyzer/analyze-response response)]
      (is (= 200 (:status analyzed)))
      (is (map? (:headers analyzed)))
      (is (= :object (get-in analyzed [:body-schema :type])))
      (is (some? (:timestamp analyzed))))))

(deftest test-find-common-headers
  (testing "Finding common headers"
    (let [headers1 {"Content-Type" "json" "X-Id" "1" "Cache" "no"}
          headers2 {"Content-Type" "json" "X-Id" "2" "Auth" "yes"}
          headers3 {"Content-Type" "json" "X-Id" "3" "Other" "val"}
          common (analyzer/find-common-headers [headers1 headers2 headers3])]
      (is (contains? common "Content-Type"))
      (is (contains? common "X-Id"))
      (is (not (contains? common "Cache")))
      (is (not (contains? common "Auth"))))))

(deftest test-detect-variations
  (testing "Detecting variations in responses"
    (let [responses [{:body {:id 1}} {:body {:id 2}} {:body {:id 3}}]
          variations (analyzer/detect-variations responses)]
      (is (= 3 (:unique-values variations)))
      (is (false? (:has-nulls variations)))
      (is (contains? (:value-types variations) :object)))
    
    (let [responses [{:body nil} {:body {:id 1}} {:body "string"}]
          variations (analyzer/detect-variations responses)]
      (is (= 3 (:unique-values variations)))
      (is (true? (:has-nulls variations)))
      (is (contains? (:value-types variations) :null))
      (is (contains? (:value-types variations) :object))
      (is (contains? (:value-types variations) :string)))))

(deftest test-schema-to-openapi
  (testing "Converting internal schema to OpenAPI format"
    (let [schema {:type :integer :min 0 :max 100}
          openapi (analyzer/schema->openapi schema)]
      (is (= "integer" (:type openapi)))
      (is (= 0 (:minimum openapi)))
      (is (= 100 (:maximum openapi))))
    
    (let [schema {:type :string :min-length 5 :max-length 50 :format :email}
          openapi (analyzer/schema->openapi schema)]
      (is (= "string" (:type openapi)))
      (is (= 5 (:minLength openapi)))
      (is (= 50 (:maxLength openapi)))
      (is (= "email" (:format openapi))))
    
    (let [schema {:type :array :min-items 1 :max-items 10 
                  :items {:type :string}}
          openapi (analyzer/schema->openapi schema)]
      (is (= "array" (:type openapi)))
      (is (= 1 (:minItems openapi)))
      (is (= 10 (:maxItems openapi)))
      (is (= "string" (get-in openapi [:items :type]))))))

(deftest test-analyze-error-responses
  (testing "Analyzing error responses"
    (let [responses [{:status 404 :body {:error "Not found"}}
                     {:status 400 :body {:message "Bad request"}}
                     {:status 500 :body {:error "Server error"}}
                     {:status 200 :body {:data "ok"}}]
          analysis (analyzer/analyze-error-responses responses)]
      (is (= 3 (:error-count analysis)))
      (is (= 1 (get-in analysis [:error-codes 404])))
      (is (= 1 (get-in analysis [:error-codes 400])))
      (is (= 1 (get-in analysis [:error-codes 500]))))))

(deftest test-suggest-test-cases
  (testing "Suggesting test cases from analysis"
    (let [analyzed {{:method :get :path "/users" :status 200}
                    {:body-schema {:type :array 
                                   :min-items 0 
                                   :max-items 10
                                   :items {:type :object}}}}
          suggestions (analyzer/suggest-test-cases analyzed)]
      (is (seq suggestions))
      (is (some #(= :schema-validation (:test-type %)) suggestions))
      (is (some #(= :array-bounds (:test-type %)) suggestions)))))

(deftest test-analyze-response-times
  (testing "Analyzing response time patterns"
    (let [responses [{:duration 100} {:duration 150} {:duration 200}
                     {:duration 120} {:duration 180}]
          analysis (analyzer/analyze-response-times responses)]
      (is (= 100 (:min analysis)))
      (is (= 200 (:max analysis)))
      (is (= 150 (:avg analysis)))
      (is (number? (:median analysis)))
      (is (number? (:p95 analysis)))
      (is (number? (:p99 analysis))))))
