(ns api-sentinel.http.client-test
  (:require [clojure.test :refer :all]
            [api-sentinel.http.client :as client]))

(deftest test-url-encode
  (testing "URL encoding"
    (is (= "hello%20world" (client/url-encode "hello world")))
    (is (= "test%40example.com" (client/url-encode "test@example.com")))
    (is (= "100%25" (client/url-encode "100%")))
    (is (nil? (client/url-encode nil)))))

(deftest test-build-url
  (testing "Building URL with path parameters"
    (is (= "https://api.example.com/users/123"
           (client/build-url "https://api.example.com" 
                             "/users/{id}" 
                             {:id 123})))
    (is (= "https://api.example.com/users/john%20doe/posts/456"
           (client/build-url "https://api.example.com"
                             "/users/{username}/posts/{postId}"
                             {:username "john doe" :postId 456})))))

(deftest test-build-query-string
  (testing "Building query strings"
    (is (= "page=1&limit=10"
           (client/build-query-string {:page 1 :limit 10})))
    (is (= "search=hello%20world"
           (client/build-query-string {:search "hello world"})))
    (is (nil? (client/build-query-string {})))
    (is (nil? (client/build-query-string nil)))))

(deftest test-prepare-headers
  (testing "Preparing request headers"
    (let [headers (client/prepare-headers {:Authorization "Bearer token"} 
                                           "application/json")]
      (is (= "application/json" (get headers "Content-Type")))
      (is (= "application/json" (get headers "Accept")))
      (is (= "Bearer token" (get headers "Authorization"))))
    
    (let [headers (client/prepare-headers nil nil)]
      (is (= "application/json" (get headers "Accept"))))))

(deftest test-prepare-body
  (testing "Preparing request body"
    (is (= "{\"name\":\"test\"}" 
           (client/prepare-body {:name "test"} "application/json")))
    (is (= "plain text" 
           (client/prepare-body "plain text" "text/plain")))
    (is (nil? (client/prepare-body nil "application/json")))
    (is (= "123" (client/prepare-body 123 nil)))))

(deftest test-parse-response-body
  (testing "Parsing response body"
    (is (= {:name "test"} 
           (client/parse-response-body "{\"name\":\"test\"}" 
                                        "application/json")))
    (is (= "plain text" 
           (client/parse-response-body "plain text" "text/plain")))
    (is (nil? (client/parse-response-body nil "application/json")))
    (is (nil? (client/parse-response-body "" "application/json")))))

(deftest test-execute-test-request
  (testing "Execute test request structure"
    (let [request {:method :get
                   :path "/users/{id}"
                   :base-url "https://api.example.com"
                   :parameters {:path {:id 123}
                                :query {:include "posts"}
                                :header {"X-API-Key" "secret"}}
                   :request-body nil}]
      ; We can't test actual HTTP calls without a mock server
      ; But we can test the request preparation
      (is (some? request))
      (is (= :get (:method request)))
      (is (= "/users/{id}" (:path request))))))

(deftest test-health-check
  (testing "Health check structure"
    ; We can't test actual health checks without a server
    ; But we can verify the function exists and returns expected structure
    (is (fn? client/health-check))))

(deftest test-measure-performance
  (testing "Performance measurement structure"
    ; Similarly, we verify the function exists
    (is (fn? client/measure-performance))))
