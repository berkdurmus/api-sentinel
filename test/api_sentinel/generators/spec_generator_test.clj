(ns api-sentinel.generators.spec-generator-test
  (:require [clojure.test :refer :all]
            [api-sentinel.generators.spec-generator :as gen]))

(deftest test-generate-string-value
  (testing "Generate string with enum"
    (let [schema {:type "string" :enum ["red" "green" "blue"]}
          result (gen/generate-string-value schema)]
      (is (contains? #{"red" "green" "blue"} result))))
  
  (testing "Generate email format"
    (let [schema {:type "string" :format "email"}
          result (gen/generate-string-value schema)]
      (is (re-matches #".*@.*\..*" result))))
  
  (testing "Generate string with length constraints"
    (let [schema {:type "string" :min-length 5 :max-length 10}
          result (gen/generate-string-value schema)]
      (is (>= (count result) 5))
      (is (<= (count result) 10)))))

(deftest test-generate-number-value
  (testing "Generate number with range"
    (let [schema {:type "number" :min 10 :max 20}
          result (gen/generate-number-value schema)]
      (is (number? result))
      (is (>= result 10))
      (is (<= result 20))))
  
  (testing "Generate number with enum"
    (let [schema {:type "number" :enum [1 2 3]}
          result (gen/generate-number-value schema)]
      (is (contains? #{1 2 3} result)))))

(deftest test-generate-boolean-value
  (testing "Generate boolean"
    (let [schema {:type "boolean"}
          result (gen/generate-boolean-value schema)]
      (is (boolean? result)))))

(deftest test-generate-array-value
  (testing "Generate array with items"
    (let [schema {:type "array"
                  :items {:type "string"}
                  :min-items 2
                  :max-items 5}
          result (gen/generate-array-value schema)]
      (is (vector? result))
      (is (>= (count result) 2))
      (is (<= (count result) 5))
      (is (every? string? result)))))

(deftest test-generate-object-value
  (testing "Generate object with properties"
    (let [schema {:type "object"
                  :properties {:name {:type "string"}
                               :age {:type "integer"}}
                  :required ["name"]}
          result (gen/generate-object-value schema)]
      (is (map? result))
      (is (contains? result :name))
      (is (string? (:name result))))))

(deftest test-generate-test-case
  (testing "Generate valid test case"
    (let [operation {:operation-id "getUser"
                     :method :get
                     :path "/users/{id}"
                     :parameters [{:name "id"
                                   :in "path"
                                   :required? true
                                   :schema {:type "integer"}}]}
          test-case (gen/generate-test-case operation :valid)]
      (is (= (:operation-id test-case) "getUser"))
      (is (= (:method test-case) :get))
      (is (= (:test-type test-case) :valid))
      (is (contains? (get-in test-case [:parameters :path]) "id"))
      (is (integer? (get-in test-case [:parameters :path "id"]))))))
