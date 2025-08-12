(ns api-sentinel.http.client
  (:require [clj-http.client :as http]
            [cheshire.core :as json]
            [clojure.string :as str]
            [taoensso.timbre :as log])
  (:import [java.net URLEncoder]))

(defn url-encode
  "URL encode a string"
  [s]
  (when s
    (URLEncoder/encode (str s) "UTF-8")))

(defn build-url
  "Build complete URL with path parameters"
  [base-url path path-params]
  (let [resolved-path (reduce-kv
                       (fn [p param-name param-value]
                         (str/replace p
                                      (re-pattern (str "\\{" (name param-name) "\\}"))
                                      (url-encode (str param-value))))
                       path
                       path-params)]
    (str base-url resolved-path)))

(defn build-query-string
  "Build query string from parameters"
  [query-params]
  (when (seq query-params)
    (str/join "&"
              (map (fn [[k v]]
                     (str (url-encode (name k)) "=" (url-encode (str v))))
                   query-params))))

(defn prepare-headers
  "Prepare headers for request"
  [headers content-type]
  (cond-> (or headers {})
    content-type (assoc "Content-Type" content-type)
    true (assoc "Accept" "application/json")))

(defn prepare-body
  "Prepare request body"
  [body content-type]
  (cond
    (nil? body) nil
    (= content-type "application/json") (json/generate-string body)
    (string? body) body
    :else (str body)))

(defn log-request
  "Log HTTP request details"
  [method url headers body]
  (log/debug "HTTP Request:"
             {:method method
              :url url
              :headers (dissoc headers "Authorization" "X-Api-Key")
              :body (when body
                      (if (> (count body) 500)
                        (str (subs body 0 500) "... [truncated]")
                        body))}))

(defn log-response
  "Log HTTP response details"
  [response]
  (log/debug "HTTP Response:"
             {:status (:status response)
              :headers (:headers response)
              :body (when-let [body (:body response)]
                      (if (> (count body) 500)
                        (str (subs body 0 500) "... [truncated]")
                        body))}))

(defn parse-response-body
  "Parse response body based on content type"
  [body content-type]
  (cond
    (nil? body) nil
    (empty? body) nil
    (and content-type (str/includes? content-type "application/json"))
    (try
      (json/parse-string body true)
      (catch Exception e
        (log/warn "Failed to parse JSON response:" (.getMessage e))
        body))
    :else body))

(defn make-request
  "Make HTTP request with error handling"
  [{:keys [method url headers body query-params timeout follow-redirects?]
    :or {timeout 30000
         follow-redirects? true}}]
  (let [full-url (if (seq query-params)
                   (str url "?" (build-query-string query-params))
                   url)
        request-opts {:method method
                      :url full-url
                      :headers headers
                      :body body
                      :timeout timeout
                      :follow-redirects follow-redirects?
                      :throw-exceptions false
                      :as :string}]
    
    (log-request method full-url headers body)
    
    (try
      (let [start-time (System/currentTimeMillis)
            response (http/request request-opts)
            end-time (System/currentTimeMillis)
            duration (- end-time start-time)]
        
        (log-response response)
        
        {:success? (<= 200 (:status response) 299)
         :status (:status response)
         :headers (:headers response)
         :body (parse-response-body (:body response)
                                    (get-in response [:headers "content-type"]))
         :raw-body (:body response)
         :duration duration
         :timestamp start-time})
      
      (catch Exception e
        (log/error e "HTTP request failed")
        {:success? false
         :error (.getMessage e)
         :exception e
         :timestamp (System/currentTimeMillis)}))))

(defn execute-test-request
  "Execute a test case request"
  [{:keys [method path base-url parameters request-body headers]
    :or {headers {}}}]
  (let [url (build-url base-url path (:path parameters))
        all-headers (merge headers
                           (:header parameters)
                           (when request-body
                             {"Content-Type" (or (:content-type request-body)
                                                 "application/json")}))
        body (when request-body
               (prepare-body (:body request-body)
                             (:content-type request-body)))]
    
    (make-request {:method method
                   :url url
                   :headers all-headers
                   :body body
                   :query-params (:query parameters)})))

(defn batch-requests
  "Execute multiple requests in parallel"
  [requests {:keys [max-parallel batch-delay]
             :or {max-parallel 10
                  batch-delay 100}}]
  (let [batches (partition-all max-parallel requests)]
    (mapcat (fn [batch]
              (let [futures (map #(future (execute-test-request %)) batch)
                    results (map deref futures)]
                (when batch-delay
                  (Thread/sleep batch-delay))
                results))
            batches)))

(defn retry-request
  "Retry a failed request with exponential backoff"
  [request {:keys [max-retries initial-delay max-delay multiplier]
            :or {max-retries 3
                 initial-delay 1000
                 max-delay 30000
                 multiplier 2}}]
  (loop [attempt 1
         delay initial-delay]
    (let [response (execute-test-request request)]
      (if (or (:success? response)
              (>= attempt max-retries)
              (<= 400 (:status response) 499)) ; Don't retry client errors
        response
        (do
          (log/info (str "Retrying request (attempt " (inc attempt) "/" max-retries ")"))
          (Thread/sleep delay)
          (recur (inc attempt)
                 (min (* delay multiplier) max-delay)))))))

(defn measure-performance
  "Measure API performance metrics"
  [request num-iterations]
  (let [results (repeatedly num-iterations #(execute-test-request request))
        durations (map :duration results)
        successful (filter :success? results)]
    {:total-requests num-iterations
     :successful-requests (count successful)
     :failed-requests (- num-iterations (count successful))
     :min-duration (apply min durations)
     :max-duration (apply max durations)
     :avg-duration (/ (reduce + durations) (count durations))
     :median-duration (nth (sort durations) (/ (count durations) 2))
     :p95-duration (nth (sort durations) (int (* 0.95 (count durations))))
     :p99-duration (nth (sort durations) (int (* 0.99 (count durations))))}))

(defn health-check
  "Perform health check on API endpoint"
  [base-url health-path]
  (let [response (make-request {:method :get
                                 :url (str base-url (or health-path "/health"))
                                 :timeout 5000})]
    {:healthy? (:success? response)
     :status (:status response)
     :response-time (:duration response)
     :timestamp (:timestamp response)}))
