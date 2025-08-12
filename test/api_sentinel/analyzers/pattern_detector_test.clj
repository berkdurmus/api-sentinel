(ns api-sentinel.analyzers.pattern-detector-test
  (:require [clojure.test :refer :all]
            [api-sentinel.analyzers.pattern-detector :as detector]))

(deftest test-detect-id-patterns
  (testing "Detecting ID patterns"
    (let [uuid-ids ["550e8400-e29b-41d4-a716-446655440000"
                    "6ba7b810-9dad-11d1-80b4-00c04fd430c8"]
          result (detector/detect-id-patterns uuid-ids)]
      (is (= :uuid (:type result)))
      (is (= "uuid" (:format result))))
    
    (let [numeric-ids [1 2 3 4 5]
          result (detector/detect-id-patterns numeric-ids)]
      (is (= :numeric (:type result)))
      (is (true? (:sequential? result)))
      (is (= 1 (:min result)))
      (is (= 5 (:max result))))
    
    (let [string-ids ["USER001" "USER002" "USER003"]
          result (detector/detect-id-patterns string-ids)]
      (is (= :string (:type result)))
      (is (map? (:patterns result))))))

(deftest test-sequential-ids?
  (testing "Checking if IDs are sequential"
    (is (true? (detector/sequential-ids? [1 2 3 4 5])))
    (is (false? (detector/sequential-ids? [1 3 5 7 9])))
    (is (false? (detector/sequential-ids? [1 2 4 5 6])))
    (is (true? (detector/sequential-ids? [10 11 12 13])))))

(deftest test-detect-string-patterns
  (testing "Detecting patterns in strings"
    (let [strings ["test001" "test002" "test003"]
          patterns (detector/detect-string-patterns strings)]
      (is (= 7 (:min-length patterns)))
      (is (= 7 (:max-length patterns)))
      (is (= "test00" (:common-prefix patterns))))))

(deftest test-common-prefixes
  (testing "Finding common prefixes"
    (let [strings ["hello-world" "hello-there" "hello-test"]
          prefixes (detector/common-prefixes strings)]
      (is (some #(= "hello-" %) prefixes)))
    
    (let [strings ["abc" "def" "ghi"]
          prefixes (detector/common-prefixes strings)]
      (is (empty? prefixes)))))

(deftest test-common-suffixes
  (testing "Finding common suffixes"
    (let [strings ["test.jpg" "image.jpg" "photo.jpg"]
          suffixes (detector/common-suffixes strings)]
      (is (some #(= ".jpg" %) suffixes)))
    
    (let [strings ["abc" "def" "ghi"]
          suffixes (detector/common-suffixes strings)]
      (is (empty? suffixes)))))

(deftest test-detect-common-format
  (testing "Detecting common format patterns"
    (is (= :numeric-string (detector/detect-common-format ["123" "456" "789"])))
    (is (= :uppercase (detector/detect-common-format ["ABC" "DEF" "GHI"])))
    (is (= :lowercase (detector/detect-common-format ["abc" "def" "ghi"])))
    (is (= :alphanumeric (detector/detect-common-format ["abc123" "def456"])))
    (is (= :snake-case (detector/detect-common-format ["first_name" "last_name"])))
    (is (= :kebab-case (detector/detect-common-format ["first-name" "last-name"])))
    (is (nil? (detector/detect-common-format ["Mixed" "Format" "123"])))))

(deftest test-detect-enum-patterns
  (testing "Detecting enumeration patterns"
    (let [values ["active" "inactive" "active" "active" "inactive" "pending"]
          result (detector/detect-enum-patterns values)]
      (is (true? (:is-enum result)))
      (is (= #{"active" "inactive" "pending"} (:values result)))
      (is (= 3 (get-in result [:frequency "active"]))))
    
    (let [values (range 100)  ; Too many unique values
          result (detector/detect-enum-patterns values)]
      (is (nil? result)))))

(deftest test-detect-date-patterns
  (testing "Detecting date patterns"
    (let [dates ["2024-01-15" "2024-02-20" "2024-03-25"]
          result (detector/detect-date-patterns dates)]
      (is (= :date (:type result)))
      (is (= :date (:format result))))
    
    (let [timestamps ["2024-01-15T10:30:00Z" "2024-02-20T15:45:00Z"]
          result (detector/detect-date-patterns timestamps)]
      (is (= :date (:type result)))
      (is (= :date-time (:format result))))
    
    (let [us-dates ["01/15/2024" "02/20/2024" "03/25/2024"]
          result (detector/detect-date-patterns us-dates)]
      (is (= :date (:type result)))
      (is (= :us-date (:format result))))))

(deftest test-detect-numeric-patterns
  (testing "Detecting numeric patterns"
    (let [numbers [1 2 3 4 5]
          result (detector/detect-numeric-patterns numbers)]
      (is (= 1 (get-in result [:range :min])))
      (is (= 5 (get-in result [:range :max])))
      (is (true? (:all-positive? result)))
      (is (true? (:all-integers? result))))
    
    (let [decimals [1.5 2.7 3.14]
          result (detector/detect-numeric-patterns decimals)]
      (is (false? (:all-integers? result)))
      (is (pos? (:decimal-places result))))))

(deftest test-count-decimal-places
  (testing "Counting decimal places"
    (is (= 0 (detector/count-decimal-places 5)))
    (is (= 1 (detector/count-decimal-places 3.5)))
    (is (= 2 (detector/count-decimal-places 3.14)))
    (is (= 3 (detector/count-decimal-places 2.718)))))

(deftest test-field-correlation
  (testing "Detecting field correlations"
    (let [records [{:id 1 :id-str "1"} {:id 2 :id-str "2"} {:id 3 :id-str "3"}]
          correlation (detector/field-correlation records :id :id)]
      (is (= :equal correlation)))
    
    (let [records [{:name "John" :lower "john"} {:name "Jane" :lower "jane"}]
          correlation (detector/field-correlation records :name :lower)]
      (is (= :lowercase-transform correlation)))))

(deftest test-detect-nested-patterns
  (testing "Detecting patterns in nested structures"
    (let [objects [{:name "John" :age 30} {:name "Jane" :age 25} {:name "Bob" :age 35}]
          result (detector/detect-nested-patterns objects)]
      (is (= :object (:type result)))
      (is (= #{:name :age} (:common-keys result))))
    
    (let [arrays [[1 2 3] [4 5 6] [7 8 9]]
          result (detector/detect-nested-patterns arrays)]
      (is (= :array (:type result)))
      (is (= 3 (get-in result [:length-range :min])))
      (is (= 3 (get-in result [:length-range :max]))))))

(deftest test-homogeneous-arrays?
  (testing "Checking if arrays are homogeneous"
    (is (true? (detector/homogeneous-arrays? [[1 2 3] [4 5 6]])))
    (is (true? (detector/homogeneous-arrays? [["a" "b"] ["c" "d"]])))
    (is (false? (detector/homogeneous-arrays? [[1 "a"] [2 "b"]])))
    (is (true? (detector/homogeneous-arrays? [[]])))))

(deftest test-detect-pagination-patterns
  (testing "Detecting pagination patterns"
    (let [responses [{:body {:page 1 :total 100 :data []}}
                     {:body {:page 2 :total 100 :data []}}]
          result (detector/detect-pagination-patterns responses)]
      (is (true? (:has-pagination result)))
      (is (= :page-based (:style result))))
    
    (let [responses [{:body {:offset 0 :limit 10 :data []}}
                     {:body {:offset 10 :limit 10 :data []}}]
          result (detector/detect-pagination-patterns responses)]
      (is (true? (:has-pagination result)))
      (is (= :offset-based (:style result))))))

(deftest test-suggest-validation-rules
  (testing "Suggesting validation rules"
    (let [enum-pattern {:is-enum true :values #{"active" "inactive"}}
          rules (detector/suggest-validation-rules enum-pattern)]
      (is (= :enum (:type rules)))
      (is (= #{"active" "inactive"} (:values rules))))
    
    (let [uuid-pattern {:format :uuid}
          rules (detector/suggest-validation-rules uuid-pattern)]
      (is (= :string (:type rules)))
      (is (= :uuid (:format rules))))
    
    (let [range-pattern {:range {:min 0 :max 100}}
          rules (detector/suggest-validation-rules range-pattern)]
      (is (= :number (:type rules)))
      (is (= 0 (:minimum rules)))
      (is (= 100 (:maximum rules))))))
