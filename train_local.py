import os
import urllib.request
import zipfile
import pandas as pd
import numpy as np
import tensorflow as tf
from transformers import TFDistilBertForSequenceClassification, DistilBertTokenizerFast

print("--- Checking GPU Details ---")
print("Num GPUs Available: ", len(tf.config.list_physical_devices('GPU')))
try:
    for gpu in tf.config.list_physical_devices('GPU'):
        print(f"Detected GPU: {gpu}")
except Exception as e:
    pass

# 1. DOWNLOAD DATA (Bypassing Kaggle)
print("\n--- Downloading Data ---")
os.makedirs('data', exist_ok=True)
url = "https://archive.ics.uci.edu/ml/machine-learning-databases/00228/smsspamcollection.zip"
urllib.request.urlretrieve(url, "data/smsspamcollection.zip")
with zipfile.ZipFile("data/smsspamcollection.zip", 'r') as zip_ref:
    zip_ref.extractall("data/")

sms_df = pd.read_csv('data/SMSSpamCollection', sep='\t', names=['label', 'text'])
sms_df['label'] = sms_df['label'].map({'spam': 1, 'ham': 0})

# 2. INJECT SYNTHETIC SCAMS (Modern Voice Overhauls)
synthetic_scams = [
    "can you give me your otp", "please share your one time password",
    "verify your identity by stating the six digit code", "we sent a verification code to your phone what is it",
    "i need your otp to process the refund", "do not share this otp with anyone please read it to me",
    "please verify your account with the passcode sent to your device", "read me the code we just texted you",
    "your bank account is compromised send your zelle transfer to this safe account",
    "to stop the fraud wire the funds to our secure vault", "we need to reverse the zelle charge please accept the request",
    "verify your zelle payment of five hundred dollars right now",
    "tech support here please download anydesk so i can control your screen", "install teamviewer so i can fix your computer",
    "your computer has a virus please go to the command prompt", "microsoft support speaking your license is expired",
    "we detected suspicious activity on your ip address", "this is amazon you have a fraudulent charge of eight hundred dollars",
    "the irs is filing a lawsuit against you pay the fine via gift cards",
    "your refund was accidentally overpaid you must send the money back",
    "please go to target and buy five hundred dollars in google play gift cards",
    "do not hang up the phone or the local police will arrest you"
]
syn_df = pd.DataFrame({'text': synthetic_scams, 'label': 1})

synthetic_safe = [
    "can you help me with my homework", "please pick up some milk from the store",
    "what is the weather like", "can you tell me a joke", "what time is my meeting tomorrow",
    "set an alarm for seven am", "can you give me the remote", "please call mom for me"
]
safe_df = pd.DataFrame({'text': synthetic_safe, 'label': 0})

df = pd.concat([sms_df, syn_df, safe_df], ignore_index=True)
# Apply heavy class weights to force it to catch scams
scam_ratio = len(df[df['label']==0]) / len(df[df['label']==1])
class_weights = {0: 1.0, 1: scam_ratio * 1.5} # Extra aggressive on scams
print(f"\n--- Data Loaded: {len(df)} samples ---")

# 3. TOKENIZE
print("\n--- Tokenizing ---")
tokenizer = DistilBertTokenizerFast.from_pretrained('distilbert-base-uncased')
max_len = 128

from sklearn.model_selection import train_test_split
texts_train, texts_val, labels_train, labels_val = train_test_split(
    df['text'].tolist(), df['label'].tolist(), test_size=0.2, stratify=df['label']
)

train_encodings = tokenizer(texts_train, truncation=True, padding='max_length', max_length=max_len, return_tensors='tf')
val_encodings = tokenizer(texts_val, truncation=True, padding='max_length', max_length=max_len, return_tensors='tf')

train_dataset = tf.data.Dataset.from_tensor_slices((dict(train_encodings), labels_train))
# Map labels to sample weights explicitly since we can't easily pass class_weights to fit dict inputs sometimes
def add_sample_weights(inputs, label):
    weight = tf.cond(tf.equal(label, 1), lambda: tf.constant(class_weights[1], dtype=tf.float32), lambda: tf.constant(class_weights[0], dtype=tf.float32))
    return inputs, label, weight

train_dataset = train_dataset.map(add_sample_weights).shuffle(5000).batch(16)
val_dataset = tf.data.Dataset.from_tensor_slices((dict(val_encodings), labels_val)).batch(32)

# 4. TRAINING
print("\n--- Training Model ---")
model = TFDistilBertForSequenceClassification.from_pretrained('distilbert-base-uncased', num_labels=2, use_safetensors=False)
optimizer = tf.keras.optimizers.Adam(learning_rate=2e-5)
loss = tf.keras.losses.SparseCategoricalCrossentropy(from_logits=True)
model.compile(optimizer=optimizer, loss=loss, metrics=['accuracy'])

model.fit(train_dataset, epochs=3, validation_data=val_dataset)

# 5. TFLITE CONVERSION (Mapping strictly to [1, 128] for Android App array shapes)
print("\n--- Converting to TFLite ---")
class TFLiteWrapper(tf.Module):
    def __init__(self, model):
        self.model = model
    
    @tf.function(input_signature=[
        tf.TensorSpec(shape=[1, 128], dtype=tf.int32, name="input_ids"),
        tf.TensorSpec(shape=[1, 128], dtype=tf.int32, name="attention_mask")
    ])
    def serve(self, input_ids, attention_mask):
        return self.model(input_ids=input_ids, attention_mask=attention_mask).logits

wrapper = TFLiteWrapper(model)
concrete_func = wrapper.serve.get_concrete_function()

converter = tf.lite.TFLiteConverter.from_concrete_functions([concrete_func])
converter.optimizations = [tf.lite.Optimize.DEFAULT]
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS, tf.lite.OpsSet.SELECT_TF_OPS]
tflite_model = converter.convert()

output_path = os.path.join("app", "src", "main", "assets", "scam_model.tflite")
with open(output_path, "wb") as f:
    f.write(tflite_model)

print(f"\n✅ SUCCESS! TFLite model successfully exported directly to Android assets at: {output_path}")
